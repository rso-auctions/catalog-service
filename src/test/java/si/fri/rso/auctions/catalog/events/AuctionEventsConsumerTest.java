package si.fri.rso.auctions.catalog.events;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.agroal.api.AgroalDataSource;
import io.nats.client.JetStream;
import io.nats.client.JetStreamApiException;
import io.nats.client.JetStreamManagement;
import io.nats.client.api.StorageType;
import io.nats.client.api.StreamConfiguration;
import io.nats.client.impl.Headers;
import io.nats.client.impl.NatsMessage;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import si.fri.rso.auctions.catalog.support.ItemRows;
import si.fri.rso.auctions.catalog.tenancy.TenantRegistry;

/** auction-service's events through a real JetStream: the stream as auction-service creates it. */
@QuarkusTest
class AuctionEventsConsumerTest {

  private static final Duration WAIT = Duration.ofSeconds(10);

  @Inject NatsConnection nats;
  @Inject AgroalDataSource dataSource;

  @BeforeEach
  void stream() throws IOException, JetStreamApiException, InterruptedException {
    JetStreamManagement jsm = connected(nats).jetStreamManagement();
    if (!jsm.getStreamNames().contains("AUCTIONS")) {
      jsm.addStream(
          StreamConfiguration.builder()
              .name("AUCTIONS")
              .subjects("auction.>")
              .storageType(StorageType.Memory)
              .build());
    }
  }

  /** The connection opens in the background; the first test may come before it. */
  static io.nats.client.Connection connected(NatsConnection nats) throws InterruptedException {
    java.time.Instant deadline = java.time.Instant.now().plusSeconds(10);
    while (true) {
      try {
        return nats.get();
      } catch (IllegalStateException e) {
        if (java.time.Instant.now().isAfter(deadline)) {
          throw e;
        }
        Thread.sleep(50);
      }
    }
  }

  @AfterEach
  void cleanUp() throws SQLException {
    ItemRows.deleteAll(dataSource, "avto", "tech");
  }

  @Test
  void scheduledAuctionPutsTheItemInAuction() throws Exception {
    UUID item = ItemRows.insert(dataSource, "avto", "seller-1", "Golf", "APPROVED", null);

    publish("auction.avto.AuctionScheduled", scheduled("avto", item));

    assertEquals("IN_AUCTION", awaitStatus("avto", item, "IN_AUCTION"));
  }

  @Test
  void theSameEventTwiceChangesNothingMore() throws Exception {
    UUID item = ItemRows.insert(dataSource, "avto", "seller-1", "Golf", "APPROVED", null);
    String event = scheduled("avto", item);

    publish("auction.avto.AuctionScheduled", event);
    awaitStatus("avto", item, "IN_AUCTION");
    long version = version("avto", item);
    publish("auction.avto.AuctionScheduled", event);
    // A later event of another item shows that the duplicate was handled before it.
    UUID other = ItemRows.insert(dataSource, "avto", "seller-1", "Polo", "APPROVED", null);
    publish("auction.avto.AuctionScheduled", scheduled("avto", other));
    awaitStatus("avto", other, "IN_AUCTION");

    assertEquals("IN_AUCTION", status("avto", item));
    assertEquals(version, version("avto", item));
  }

  @Test
  void anItemThatIsNoLongerApprovedStaysAsItIs() throws Exception {
    UUID draft = ItemRows.insert(dataSource, "avto", "seller-1", "Golf", "DRAFT", null);
    UUID marker = ItemRows.insert(dataSource, "avto", "seller-1", "Polo", "APPROVED", null);

    publish("auction.avto.AuctionScheduled", scheduled("avto", draft));
    publish("auction.avto.AuctionScheduled", scheduled("avto", marker));
    awaitStatus("avto", marker, "IN_AUCTION");

    assertEquals("DRAFT", status("avto", draft));
  }

  @Test
  void brokenEventsAreDroppedAndTheNextOnesStillArrive() throws Exception {
    UUID item = ItemRows.insert(dataSource, "tech", "seller-1", "Laptop", "APPROVED", null);

    publish("auction.tech.AuctionScheduled", "not json");
    publish("auction.tech.AuctionScheduled", scheduled("avto", item));
    publish("auction.tech.AuctionScheduled", "{\"tenantId\":\"tech\",\"itemId\":\"x\",\"auctionId\":\"y\"}");
    publish("auction.tech.AuctionScheduled", scheduled("tech", item));

    assertEquals("IN_AUCTION", awaitStatus("tech", item, "IN_AUCTION"));
  }

  @Test
  void eventsOfAnotherTenantDoNotTouchThisOne() throws Exception {
    UUID item = ItemRows.insert(dataSource, "avto", "seller-1", "Golf", "APPROVED", null);
    UUID marker = ItemRows.insert(dataSource, "tech", "seller-1", "Laptop", "APPROVED", null);

    // The item id of avto under the tenant tech: looked up in tech's schema, where it does not exist.
    publish("auction.tech.AuctionScheduled", scheduled("tech", item));
    publish("auction.tech.AuctionScheduled", scheduled("tech", marker));
    awaitStatus("tech", marker, "IN_AUCTION");

    assertEquals("APPROVED", status("avto", item));
  }

  @Test
  void soldItemIsSoldAndStaysSold() throws Exception {
    UUID item = ItemRows.insert(dataSource, "avto", "seller-1", "Golf", "APPROVED", null);
    UUID auction = UUID.randomUUID();

    publish("auction.avto.AuctionScheduled", scheduled("avto", item, auction));
    publish("auction.avto.AuctionEnded", ended("avto", item, auction, "SOLD"));

    assertEquals("SOLD", awaitStatus("avto", item, "SOLD"));
    publish("auction.avto.AuctionEnded", ended("avto", item, auction, "SOLD"));
    publish("auction.avto.AuctionScheduled", scheduled("avto", item, auction));
    awaitMarker();
    assertEquals("SOLD", status("avto", item));
  }

  @Test
  void unsoldItemCanBeAuctionedAgainAndLateRepeatsDoNotTouchTheNewAuction() throws Exception {
    UUID item = ItemRows.insert(dataSource, "avto", "seller-1", "Golf", "APPROVED", null);
    UUID first = UUID.randomUUID();
    publish("auction.avto.AuctionScheduled", scheduled("avto", item, first));
    awaitStatus("avto", item, "IN_AUCTION");
    publish("auction.avto.AuctionEnded", ended("avto", item, first, "RESERVE_NOT_MET"));
    assertEquals("APPROVED", awaitStatus("avto", item, "APPROVED"));

    publish("auction.avto.AuctionScheduled", scheduled("avto", item, first));
    awaitMarker();
    assertEquals("APPROVED", status("avto", item), "the first auction's start delivered again");

    publish("auction.avto.AuctionScheduled", scheduled("avto", item, UUID.randomUUID()));
    awaitStatus("avto", item, "IN_AUCTION");
    publish("auction.avto.AuctionEnded", ended("avto", item, first, "RESERVE_NOT_MET"));
    awaitMarker();
    assertEquals("IN_AUCTION", status("avto", item), "the first auction's end delivered again");
  }

  @Test
  void endsAnAuctionFromBeforeTheItemRememberedIt() throws Exception {
    UUID item = ItemRows.insert(dataSource, "avto", "seller-1", "Golf", "IN_AUCTION", null);

    publish("auction.avto.AuctionEnded", ended("avto", item, UUID.randomUUID(), "NO_BIDS"));

    assertEquals("APPROVED", awaitStatus("avto", item, "APPROVED"));
  }

  @Test
  void anUnknownOutcomeIsDroppedNotTakenForUnsold() throws Exception {
    UUID item = ItemRows.insert(dataSource, "avto", "seller-1", "Golf", "IN_AUCTION", null);

    publish("auction.avto.AuctionEnded", ended("avto", item, UUID.randomUUID(), "SOMETHING_NEW"));
    awaitMarker();

    assertEquals("IN_AUCTION", status("avto", item));
  }

  /** The order of events is JetStream's: a failed event waiting for its next attempt holds back the ones after it. */
  @Test
  void eventsAreDeliveredOneAtATime() throws Exception {
    awaitMarker();
    assertEquals(
        1,
        nats.get()
            .getStreamContext("AUCTIONS")
            .getConsumerInfo(ConfigProvider.getConfig().getValue("rso.events.consumer-name", String.class))
            .getConsumerConfiguration()
            .getMaxAckPending());
  }

  /** An event of another item, handled after all earlier ones: they are done by now. */
  private void awaitMarker() throws Exception {
    UUID marker = ItemRows.insert(dataSource, "avto", "seller-1", "Polo", "APPROVED", null);
    publish("auction.avto.AuctionScheduled", scheduled("avto", marker));
    assertEquals("IN_AUCTION", awaitStatus("avto", marker, "IN_AUCTION"));
  }

  private void publish(String subject, String payload) throws Exception {
    JetStream js = nats.get().jetStream();
    Headers headers = new Headers().add("Nats-Msg-Id", UUID.randomUUID().toString());
    js.publish(
        NatsMessage.builder()
            .subject(subject)
            .headers(headers)
            .data(payload.getBytes(StandardCharsets.UTF_8))
            .build());
  }

  private static String scheduled(String tenant, UUID item) {
    return scheduled(tenant, item, UUID.randomUUID());
  }

  private static String ended(String tenant, UUID item, UUID auction, String outcome) {
    return "{\"auctionId\":\"%s\",\"tenantId\":\"%s\",\"itemId\":\"%s\",\"outcome\":\"%s\"}"
        .formatted(auction, tenant, item, outcome);
  }

  private static String scheduled(String tenant, UUID item, UUID auction) {
    return """
        {"auctionId":"%s","tenantId":"%s","itemId":"%s","sellerId":"seller-1","title":"Golf",
         "startingPrice":100.00,"currency":"EUR","startsAt":"2027-01-01T10:00:00Z","endsAt":"2027-01-02T10:00:00Z"}
        """
        .formatted(auction, tenant, item);
  }

  private String awaitStatus(String tenant, UUID item, String expected) throws Exception {
    Instant deadline = Instant.now().plus(WAIT);
    String status = status(tenant, item);
    while (!expected.equals(status) && Instant.now().isBefore(deadline)) {
      Thread.sleep(50);
      status = status(tenant, item);
    }
    return status;
  }

  private String status(String tenant, UUID item) throws SQLException {
    return column(tenant, item, "status");
  }

  private long version(String tenant, UUID item) throws SQLException {
    return Long.parseLong(column(tenant, item, "version"));
  }

  private String column(String tenant, UUID item, String column) throws SQLException {
    String sql = "select " + column + " from " + TenantRegistry.schemaFor(tenant) + ".items where id = ?";
    try (Connection connection = dataSource.getConnection();
        PreparedStatement statement = connection.prepareStatement(sql)) {
      statement.setObject(1, item);
      try (ResultSet rows = statement.executeQuery()) {
        return rows.next() ? rows.getString(1) : null;
      }
    }
  }
}
