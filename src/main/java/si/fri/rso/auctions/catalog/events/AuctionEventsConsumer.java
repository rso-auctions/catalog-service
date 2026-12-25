package si.fri.rso.auctions.catalog.events;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.nats.client.ConsumeOptions;
import io.nats.client.ConsumerContext;
import io.nats.client.JetStreamApiException;
import io.nats.client.Message;
import io.nats.client.MessageConsumer;
import io.nats.client.StreamContext;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.nats.client.api.AckPolicy;
import io.nats.client.api.ConsumerConfiguration;
import io.nats.client.api.DeliverPolicy;
import io.quarkus.runtime.ShutdownEvent;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.annotation.Priority;
import jakarta.enterprise.event.Observes;
import jakarta.interceptor.Interceptor;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;
import si.fri.rso.auctions.catalog.logging.LogContext;
import si.fri.rso.auctions.catalog.tenancy.TenantRegistry;
import si.fri.rso.auctions.catalog.tenancy.UnknownTenantException;

/**
 * Consumes auction-service's events from JetStream (stream {@value #STREAM}) for this copy's tenants, with a durable
 * pull consumer: events published while catalog-service was down are delivered when it is back. Every event is
 * acknowledged only after its change is committed, so a crash in between delivers it again; the handlers are
 * idempotent for that. An event that can never be handled (no JSON, unknown tenant) is terminated instead of being
 * delivered forever; one that failed for a passing reason (database down) is delivered again after a pause that grows
 * with each attempt, without a limit: dropping it would leave the item in the wrong status for good. The events after
 * it wait meanwhile, so they are always applied in the order in which they happened.
 */
@ApplicationScoped
public class AuctionEventsConsumer {

  private static final Logger LOG = Logger.getLogger(AuctionEventsConsumer.class);
  static final String STREAM = "AUCTIONS";
  static final String AUCTION_SCHEDULED = "AuctionScheduled";
  static final String AUCTION_ENDED = "AuctionEnded";

  /** The event types that change the catalog; others (bids) are not even delivered. */
  private static final List<String> TYPES = List.of(AUCTION_SCHEDULED, AUCTION_ENDED);
  /** JetStream's error code for a stream that does not exist. */
  private static final int STREAM_NOT_FOUND = 10059;
  /** JetStream's error code for a consumer that does not exist. */
  private static final int CONSUMER_NOT_FOUND = 10014;
  /** How often the background thread checks that the durable consumer still exists (it is recreated if not). */
  private static final Duration WATCH_INTERVAL = Duration.ofSeconds(30);
  private static final Duration MAX_RETRY_DELAY = Duration.ofMinutes(1);

  private final NatsConnection nats;
  private final TenantRegistry tenants;
  private final ItemAuctionEvents items;
  private final ObjectMapper json;
  private final MeterRegistry metrics;
  private final String consumerName;
  private final Duration retryDelay;

  private volatile boolean running = true;
  private volatile MessageConsumer consumer;
  private Thread starter;

  public AuctionEventsConsumer(
      NatsConnection nats,
      TenantRegistry tenants,
      ItemAuctionEvents items,
      ObjectMapper json,
      MeterRegistry metrics,
      @ConfigProperty(name = "rso.events.consumer-name") String consumerName,
      @ConfigProperty(name = "rso.events.retry-delay") Duration retryDelay) {
    this.nats = nats;
    this.tenants = tenants;
    this.items = items;
    this.json = json;
    this.metrics = metrics;
    this.consumerName = consumerName;
    this.retryDelay = retryDelay;
  }

  /** Subjects of the events this copy handles: only its own tenants. */
  List<String> subjects() {
    return tenants.ids().stream()
        .flatMap(tenant -> TYPES.stream().map(type -> "auction." + tenant + "." + type))
        .toList();
  }

  void onStart(@Observes StartupEvent event) {
    // Counters exist from the start, at 0: Prometheus would not see the first increase of one that appears at 1.
    for (String result : List.of("handled", "retried", "dropped")) {
      TYPES.forEach(type -> counter(type, result));
      counter("other", result);
    }
    // The stream is created by auction-service; until it exists (or NATS is reachable) keep trying in the background.
    starter = Thread.ofVirtual().name("auction-events-start").start(this::startWhenStreamExists);
  }

  // Before the NATS connection closes (its observer has the default priority, which runs later).
  void onStop(@Observes @Priority(Interceptor.Priority.APPLICATION) ShutdownEvent event) {
    running = false;
    if (starter != null) {
      starter.interrupt();
    }
    MessageConsumer current = consumer;
    if (current != null) {
      current.stop();
    }
  }

  /**
   * Creates the durable consumer as soon as NATS and the stream are there, then checks every 30 s that it still
   * exists and creates it again if it was deleted (any pod can manage streams while NATS has no authentication).
   */
  private void startWhenStreamExists() {
    boolean reported = false;
    while (running) {
      try {
        if (consumer == null) {
          consumer = start();
          LOG.infof("Consuming %s from stream %s as %s", subjects(), STREAM, consumerName);
          reported = false;
        } else {
          nats.get().getStreamContext(STREAM).getConsumerInfo(consumerName);
        }
      } catch (JetStreamApiException e) {
        if (consumer != null && (e.getApiErrorCode() == CONSUMER_NOT_FOUND || e.getApiErrorCode() == STREAM_NOT_FOUND)) {
          LOG.warnf("Consumer %s is gone (%s); creating it again", consumerName, e.getMessage());
          consumer.stop();
          consumer = null;
          continue;
        }
        if (!reported) {
          LOG.infof("Stream %s not usable yet (%s); trying again", STREAM, e.getMessage());
          reported = true;
        }
      } catch (IOException | RuntimeException e) {
        if (!reported) {
          LOG.infof("NATS not usable yet (%s); trying again", e.getMessage());
          reported = true;
        }
      }
      try {
        Thread.sleep(consumer == null ? retryDelay : WATCH_INTERVAL);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return;
      }
    }
  }

  private MessageConsumer start() throws IOException, JetStreamApiException {
    StreamContext stream = nats.get().getStreamContext(STREAM);
    ConsumerContext context =
        stream.createOrUpdateConsumer(
            ConsumerConfiguration.builder()
                .durable(consumerName)
                .filterSubjects(subjects())
                .deliverPolicy(DeliverPolicy.All)
                .ackPolicy(AckPolicy.Explicit)
                .ackWait(Duration.ofSeconds(30))
                // No limit: an event that keeps failing for a passing reason is retried until it succeeds.
                .maxDeliver(-1)
                // Strictly in order, over all replicas: the next event is delivered only after this one is
                // acknowledged, also while a failed one waits for its next attempt. Otherwise the end of an auction
                // could overtake its start, or the next auction's start the end of the previous one.
                .maxAckPending(1)
                .build());
    // Pulls expire after 10 s with idle heartbeats: after NATS was away the client notices the missing heartbeats and
    // pulls again within about 15 s (the default of 30 s took about 40 s).
    return context.consume(ConsumeOptions.builder().batchSize(10).expiresIn(10_000).build(), this::handle);
  }

  /** One message: subject auction.<tenant>.<type>, payload the event as auction-service stored it. */
  void handle(Message message) {
    String[] parts = message.getSubject().split("\\.");
    String tenant = parts.length == 3 && tenants.isKnown(parts[1]) ? parts[1] : null;
    try (var _ = LogContext.withTenant(tenant)) {
      handle(message, parts);
    }
  }

  private void handle(Message message, String[] parts) {
    String subject = message.getSubject();
    try {
      if (parts.length != 3 || !"auction".equals(parts[0])) {
        throw new MalformedEventException("unexpected subject " + subject);
      }
      String tenant = parts[1];
      if (!tenants.isKnown(tenant)) {
        throw new MalformedEventException("tenant " + tenant + " is not served here");
      }
      if (TYPES.contains(parts[2])) {
        JsonNode event = parse(message.getData());
        if (!tenant.equals(event.path("tenantId").asText())) {
          throw new MalformedEventException("tenantId of the payload does not match the subject");
        }
        UUID itemId = uuid(event, "itemId");
        UUID auctionId = uuid(event, "auctionId");
        if (AUCTION_SCHEDULED.equals(parts[2])) {
          items.auctionScheduled(tenant, itemId, auctionId);
        } else {
          items.auctionEnded(tenant, itemId, auctionId, sold(event));
        }
      }
      message.ack();
      count(parts[2], "handled");
    } catch (MalformedEventException | UnknownTenantException e) {
      // An alert looks for "cannot be handled and is dropped" (platform repository, monitoring/alerting). The sequence
      // finds the event in the stream: nats stream get AUCTIONS <sequence>.
      LOG.errorf("Event %s (%s) cannot be handled and is dropped: %s", subject, sequence(message), e.getMessage());
      message.term();
      count(parts[parts.length - 1], "dropped");
    } catch (RuntimeException e) {
      long attempt = message.isJetStream() ? message.metaData().deliveredCount() : 1;
      Duration delay = retryDelay.multipliedBy(Math.min(attempt, 12));
      if (delay.compareTo(MAX_RETRY_DELAY) > 0) {
        delay = MAX_RETRY_DELAY;
      }
      if (attempt % 10 == 0) {
        LOG.errorf(e, "Event %s failed %d times; delivered again in %s", subject, attempt, delay);
      } else {
        LOG.warnf("Event %s failed (attempt %d, %s); delivered again in %s", subject, attempt, e, delay);
      }
      message.nakWithDelay(delay);
      count(parts[parts.length - 1], "retried");
    }
  }

  private void count(String type, String result) {
    counter(TYPES.contains(type) ? type : "other", result).increment();
  }

  private Counter counter(String type, String result) {
    return metrics.counter("catalog.auction.events", "type", type, "result", result);
  }

  private JsonNode parse(byte[] data) {
    try {
      return json.readTree(data);
    } catch (IOException e) {
      throw new MalformedEventException("payload is no JSON");
    }
  }

  /** Whether the auction sold the item; an outcome not known here must not silently count as "not sold". */
  private static boolean sold(JsonNode event) {
    String outcome = event.path("outcome").asText();
    return switch (outcome) {
      case "SOLD" -> true;
      case "RESERVE_NOT_MET", "NO_BIDS" -> false;
      default -> throw new MalformedEventException("unknown outcome " + outcome);
    };
  }

  private static UUID uuid(JsonNode event, String field) {
    try {
      return UUID.fromString(event.path(field).asText());
    } catch (IllegalArgumentException e) {
      throw new MalformedEventException(field + " is no UUID");
    }
  }

  /** An event that will never succeed, however often it is delivered. */
  static class MalformedEventException extends RuntimeException {
    MalformedEventException(String message) {
      super(message);
    }
  }

  private static String sequence(Message message) {
    return message.isJetStream() ? "sequence " + message.metaData().streamSequence() : "no sequence";
  }
}
