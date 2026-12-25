package si.fri.rso.auctions.catalog.service.impl;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.OptimisticLockException;
import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import si.fri.rso.auctions.catalog.exceptions.InvalidPhotoException;
import si.fri.rso.auctions.catalog.exceptions.ItemNotEditableException;
import si.fri.rso.auctions.catalog.exceptions.ItemNotFoundException;
import si.fri.rso.auctions.catalog.exceptions.ItemVersionConflictException;
import si.fri.rso.auctions.catalog.exceptions.PhotoStorageException;
import si.fri.rso.auctions.catalog.exceptions.PhotosBusyException;
import si.fri.rso.auctions.catalog.lib.dto.Item;
import si.fri.rso.auctions.catalog.photos.PhotoKey;
import si.fri.rso.auctions.catalog.photos.PhotoSize;
import si.fri.rso.auctions.catalog.photos.PhotoStore;
import si.fri.rso.auctions.catalog.photos.PhotoType;
import si.fri.rso.auctions.catalog.photos.StoredPhoto;
import si.fri.rso.auctions.catalog.service.ItemService;
import si.fri.rso.auctions.catalog.service.PhotoService;
import si.fri.rso.auctions.catalog.tenancy.TenantContext;

/** Default implementation of {@link PhotoService}. Not transactional: no database connection waits for storage. */
@ApplicationScoped
public class PhotoServiceImpl implements PhotoService {

  /** Each upload holds the whole photo in memory; the pod's heap is 256 MB. */
  private static final int MAX_UPLOADS = 8;

  /** Far fewer than the server's 200 worker threads: when storage is slow, the rest of the service still has threads. */
  private static final int MAX_DOWNLOADS = 40;

  private final Semaphore uploads = new Semaphore(MAX_UPLOADS);
  private final Semaphore downloads = new Semaphore(MAX_DOWNLOADS);

  private final ItemService itemService;
  private final PhotoStore photoStore;
  private final TenantContext tenantContext;
  private final int maxSize;

  public PhotoServiceImpl(
      ItemService itemService,
      PhotoStore photoStore,
      TenantContext tenantContext,
      @ConfigProperty(name = "rso.photos.max-size-bytes") int maxSize) {
    this.itemService = itemService;
    this.photoStore = photoStore;
    this.tenantContext = tenantContext;
    this.maxSize = maxSize;
  }

  @Override
  public Item upload(UUID itemId, long version, InputStream body) {
    return limited(uploads, () -> store(itemId, version, read(body)));
  }

  private Item store(UUID itemId, long version, byte[] content) {
    PhotoType type =
        PhotoType.of(content).orElseThrow(() -> new InvalidPhotoException("The photo must be a JPEG, PNG or WebP."));
    // Before the upload, so that nobody can fill the storage with photos of items they may not change.
    itemService.requireEditable(itemId, version);
    PhotoKey key = key(itemId, UUID.randomUUID());
    try {
      photoStore.save(key, content, type);
      return itemService.setPhoto(itemId, version, key.photoId());
    } catch (PhotoStorageException
        | ItemNotFoundException
        | ItemNotEditableException
        | ItemVersionConflictException
        | OptimisticLockException e) {
      // The item surely does not use the photo. After any other failure it might (a commit without an answer), and an
      // unused file is better than an item without its photo.
      photoStore.discard(key);
      throw e;
    }
  }

  private byte[] read(InputStream body) {
    byte[] content;
    try {
      content = body.readNBytes(maxSize + 1);
    } catch (IOException e) {
      throw new InvalidPhotoException("The photo did not arrive whole.");
    }
    if (content.length > maxSize) {
      throw new InvalidPhotoException("The photo must not be larger than " + maxSize / (1024 * 1024) + " MB.");
    }
    return content;
  }

  @Override
  public Optional<StoredPhoto> find(UUID itemId, UUID photoId, PhotoSize size) {
    return limited(downloads, () -> photoStore.find(key(itemId, photoId), size));
  }

  private static <T> T limited(Semaphore permits, Supplier<T> action) {
    if (!permits.tryAcquire()) {
      throw new PhotosBusyException();
    }
    try {
      return action.get();
    } finally {
      permits.release();
    }
  }

  private PhotoKey key(UUID itemId, UUID photoId) {
    return new PhotoKey(tenantContext.getTenantId().orElseThrow(), itemId, photoId);
  }
}
