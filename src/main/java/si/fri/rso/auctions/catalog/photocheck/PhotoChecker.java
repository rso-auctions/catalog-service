package si.fri.rso.auctions.catalog.photocheck;

import io.micrometer.core.instrument.MeterRegistry;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.event.TransactionPhase;
import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Semaphore;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;
import si.fri.rso.auctions.catalog.exceptions.PhotoStorageException;
import si.fri.rso.auctions.catalog.lib.dto.PhotoConcern;
import si.fri.rso.auctions.catalog.logging.LogContext;
import si.fri.rso.auctions.catalog.persistence.ItemRepository;
import si.fri.rso.auctions.catalog.persistence.models.PhotoCheckResult;
import si.fri.rso.auctions.catalog.photos.PhotoKey;
import si.fri.rso.auctions.catalog.photos.PhotoSize;
import si.fri.rso.auctions.catalog.photos.PhotoStore;
import si.fri.rso.auctions.catalog.photos.StoredPhoto;
import si.fri.rso.auctions.catalog.tenancy.TenantScope;

/**
 * Checks the photo of a submitted item in the background and leaves the outcome for the moderator. Nobody waits for
 * it: submitting works the same when the check is slow, down or not set up. If the pod stops meanwhile, the item stays
 * without an outcome, which the moderator sees as "not checked".
 */
@ApplicationScoped
public class PhotoChecker {

  private static final Logger LOG = Logger.getLogger(PhotoChecker.class);

  /** Each one holds a photo in memory, and the free tier of Content Safety takes five requests per second. */
  private static final int AT_A_TIME = 2;

  private final Semaphore permits = new Semaphore(AT_A_TIME, true);

  private final PhotoStore photoStore;
  private final ContentSafetyClient contentSafety;
  private final ItemRepository itemRepository;
  private final TenantScope tenantScope;
  private final MeterRegistry metrics;
  private final Duration wait;
  private final Duration pause;

  public PhotoChecker(
      PhotoStore photoStore,
      ContentSafetyClient contentSafety,
      ItemRepository itemRepository,
      TenantScope tenantScope,
      MeterRegistry metrics,
      @ConfigProperty(name = "rso.photo-check.wait") Duration wait,
      @ConfigProperty(name = "rso.photo-check.pause") Duration pause) {
    this.photoStore = photoStore;
    this.contentSafety = contentSafety;
    this.itemRepository = itemRepository;
    this.tenantScope = tenantScope;
    this.metrics = metrics;
    this.wait = wait;
    this.pause = pause;
  }

  void check(@Observes(during = TransactionPhase.AFTER_SUCCESS) PhotoSubmitted submitted) {
    String requestId = LogContext.requestId();
    Thread.ofVirtual()
        .name("photo-check")
        .start(
            () -> {
              LogContext.put(LogContext.REQUEST_ID, requestId);
              try (var _ = LogContext.withTenant(submitted.key().tenantId())) {
                check(submitted.key());
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              } catch (RuntimeException e) {
                LOG.errorf(e, "Outcome of the check of photo %s is not stored", submitted.key().photoId());
              }
            });
  }

  private void check(PhotoKey key) throws InterruptedException {
    Optional<Set<PhotoConcern>> concerns = Optional.empty();
    try {
      if (contentSafety.isConfigured()) {
        concerns = concerns(key);
        if (concerns.isEmpty()) {
          LOG.warnf("Photo %s is not checked: its sizes were not in storage within %s", key.photoId(), wait);
        }
      }
    } catch (RuntimeException e) {
      // Whatever went wrong, the moderator should know that nobody looked at the photo.
      LOG.warnf(e, "Photo %s is not checked", key.photoId());
    }
    PhotoCheckResult result =
        concerns
            .map(found -> found.isEmpty() ? PhotoCheckResult.CLEAR : PhotoCheckResult.FLAGGED)
            .orElse(PhotoCheckResult.NOT_CHECKED);
    Set<PhotoConcern> found = concerns.orElse(Set.of());
    boolean stored =
        tenantScope.call(
            key.tenantId(),
            () ->
                QuarkusTransaction.requiringNew()
                    .call(() -> itemRepository.savePhotoCheck(key.itemId(), key.photoId(), result, found)));
    if (stored) {
      metrics.counter("catalog.photo.checks", "result", result.name()).increment();
    }
  }

  /**
   * Checks the size that moderators see: it is small enough for Content Safety, and it no longer says where the photo
   * was taken. The function may still be making it, so this waits for it; empty if it does not come.
   */
  private Optional<Set<PhotoConcern>> concerns(PhotoKey key) throws InterruptedException {
    long end = System.nanoTime() + wait.toNanos();
    while (true) {
      permits.acquire();
      try {
        Optional<StoredPhoto> photo = find(key);
        if (photo.isPresent()) {
          return Optional.of(contentSafety.concerns(photo.get().content()));
        }
      } finally {
        permits.release();
      }
      if (System.nanoTime() >= end) {
        return Optional.empty();
      }
      Thread.sleep(pause);
    }
  }

  /** Storage that does not answer is the same as a photo that is not there yet: worth another try. */
  private Optional<StoredPhoto> find(PhotoKey key) {
    try {
      return photoStore.find(key, PhotoSize.LARGE);
    } catch (PhotoStorageException e) {
      LOG.debugf(e, "Storage does not answer for photo %s", key.photoId());
      return Optional.empty();
    }
  }
}
