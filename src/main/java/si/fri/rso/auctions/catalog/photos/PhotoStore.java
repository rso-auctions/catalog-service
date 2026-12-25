package si.fri.rso.auctions.catalog.photos;

import com.azure.core.http.jdk.httpclient.JdkHttpClientBuilder;
import com.azure.core.util.BinaryData;
import com.azure.core.util.Context;
import com.azure.storage.blob.BlobContainerClient;
import com.azure.storage.blob.BlobServiceClient;
import com.azure.storage.blob.BlobServiceClientBuilder;
import com.azure.storage.blob.models.BlobDownloadContentResponse;
import com.azure.storage.blob.models.BlobHttpHeaders;
import com.azure.storage.blob.models.BlobStorageException;
import com.azure.storage.blob.models.DownloadRetryOptions;
import com.azure.storage.blob.options.BlobParallelUploadOptions;
import com.azure.storage.common.policy.RequestRetryOptions;
import com.azure.storage.common.policy.RetryPolicyType;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.event.TransactionPhase;
import java.time.Duration;
import java.util.Optional;
import java.util.function.Supplier;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;
import si.fri.rso.auctions.catalog.exceptions.PhotoStorageException;

/**
 * Photos in Azure Blob Storage, in two private containers. This service writes originals; the thumbnail function is
 * triggered by each new one and writes the versions that everyone may see, without the original's metadata (a phone
 * writes the place into every photo). Browsers get them through this service, which keeps tenants apart.
 */
@ApplicationScoped
public class PhotoStore {

  private static final Logger LOG = Logger.getLogger(PhotoStore.class);

  /** How long one answer may take. The SDK's own per-try timeout does not stop its blocking calls, the client's does. */
  private static final Duration ANSWER = Duration.ofSeconds(3);

  /** The longest any call here may take, retry included. */
  private static final Duration CALL = Duration.ofSeconds(7);

  private static final RequestRetryOptions TWO_TRIES =
      new RequestRetryOptions(
          RetryPolicyType.FIXED, 2, ANSWER, Duration.ofMillis(300), Duration.ofMillis(300), null);

  @ConfigProperty(name = "rso.photos.connection-string")
  Optional<String> connectionString;

  @ConfigProperty(name = "rso.photos.originals-container")
  String originalsContainer;

  @ConfigProperty(name = "rso.photos.versions-container")
  String versionsContainer;

  private volatile BlobServiceClient client;
  private volatile boolean originalsExist;

  /**
   * Stores an original; the thumbnail function takes it from there.
   *
   * @throws PhotoStorageException if Blob Storage is not configured or does not answer
   */
  public void save(PhotoKey key, byte[] content, PhotoType type) {
    guarded(
        () -> {
          BlobContainerClient originals = originals();
          if (!originalsExist) {
            originals.createIfNotExistsWithResponse(null, CALL, Context.NONE);
            originalsExist = true;
          }
          try {
            return originals
                .getBlobClient(key.original())
                .uploadWithResponse(
                    new BlobParallelUploadOptions(BinaryData.fromBytes(content))
                        .setHeaders(new BlobHttpHeaders().setContentType(type.mediaType())),
                    CALL,
                    Context.NONE);
          } catch (BlobStorageException e) {
            // The container may have been deleted meanwhile; the next upload creates it again.
            originalsExist = false;
            throw e;
          }
        });
  }

  /**
   * A version of the photo; empty while the function has not made it yet (or there is no such photo).
   *
   * @throws PhotoStorageException if Blob Storage is not configured or does not answer
   */
  public Optional<StoredPhoto> find(PhotoKey key, PhotoSize size) {
    return guarded(
        () -> {
          try {
            BlobDownloadContentResponse answer =
                versions()
                    .getBlobClient(key.version(size))
                    .downloadContentWithResponse(
                        new DownloadRetryOptions().setMaxRetryRequests(0), null, null, false, CALL, Context.NONE);
            return Optional.of(
                new StoredPhoto(answer.getValue().toBytes(), answer.getDeserializedHeaders().getContentType()));
          } catch (BlobStorageException e) {
            if (e.getStatusCode() == 404) {
              return Optional.empty();
            }
            throw e;
          }
        });
  }

  /** Deletes the photo once the change of the item is committed. */
  void deleteRemoved(@Observes(during = TransactionPhase.AFTER_SUCCESS) PhotoRemoved removed) {
    discard(removed.key());
  }

  /**
   * Deletes the original and its versions in the background, so that nobody waits for it. A failure leaves only unused
   * files behind. The original goes first: the thumbnail function looks for it after writing, and deletes its own
   * versions if it is gone.
   */
  public void discard(PhotoKey key) {
    Thread.ofVirtual()
        .name("photo-discard")
        .start(
            () -> {
              delete(this::originals, key.original());
              for (PhotoSize size : PhotoSize.values()) {
                delete(this::versions, key.version(size));
              }
            });
  }

  private static void delete(Supplier<BlobContainerClient> container, String name) {
    try {
      guarded(() -> container.get().getBlobClient(name).deleteIfExistsWithResponse(null, null, CALL, Context.NONE));
    } catch (PhotoStorageException e) {
      LOG.warnf(e, "File %s stays in Blob Storage although no item uses it", name);
    }
  }

  private BlobContainerClient originals() {
    return client().getBlobContainerClient(originalsContainer);
  }

  private BlobContainerClient versions() {
    return client().getBlobContainerClient(versionsContainer);
  }

  /** Created on first use: the service also runs without storage, only photos are unavailable then. */
  private BlobServiceClient client() {
    if (client == null) {
      synchronized (this) {
        if (client == null) {
          client =
              new BlobServiceClientBuilder()
                  .connectionString(
                      connectionString.orElseThrow(
                          () -> new PhotoStorageException("rso.photos.connection-string is not set", null)))
                  .httpClient(
                      new JdkHttpClientBuilder()
                          .connectionTimeout(Duration.ofSeconds(2))
                          .responseTimeout(ANSWER)
                          .readTimeout(ANSWER)
                          .build())
                  .retryOptions(TWO_TRIES)
                  .buildClient();
        }
      }
    }
    return client;
  }

  /** The SDK reports failures as several unrelated runtime exceptions; callers get one. */
  private static <T> T guarded(Supplier<T> action) {
    try {
      return action.get();
    } catch (PhotoStorageException e) {
      throw e;
    } catch (RuntimeException e) {
      throw new PhotoStorageException("Blob Storage failed", e);
    }
  }
}
