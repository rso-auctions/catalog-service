package si.fri.rso.auctions.catalog.service;

import java.io.InputStream;
import java.util.Optional;
import java.util.UUID;
import si.fri.rso.auctions.catalog.lib.dto.Item;
import si.fri.rso.auctions.catalog.photos.PhotoSize;
import si.fri.rso.auctions.catalog.photos.StoredPhoto;

/** Photos of items: one per item, part of what a moderator reviews. */
public interface PhotoService {

  /**
   * Sets or replaces the photo of the seller's draft or rejected item; a rejected item becomes a draft again.
   *
   * @param version the item's version the change is based on
   * @throws si.fri.rso.auctions.catalog.exceptions.InvalidPhotoException if the content is no accepted image or too big
   * @throws si.fri.rso.auctions.catalog.exceptions.PhotosBusyException if too many uploads are running; the body is not
   *     read then
   * @throws si.fri.rso.auctions.catalog.exceptions.PhotoStorageException if Blob Storage does not answer; the item is
   *     unchanged
   * @throws si.fri.rso.auctions.catalog.exceptions.ItemNotFoundException if there is no such item or the user may not
   *     see it
   * @throws si.fri.rso.auctions.catalog.exceptions.NotItemOwnerException if the user is not the item's seller
   * @throws si.fri.rso.auctions.catalog.exceptions.ItemNotEditableException if the item is neither a draft nor rejected
   * @throws si.fri.rso.auctions.catalog.exceptions.ItemVersionConflictException if the item changed since
   */
  Item upload(UUID itemId, long version, InputStream body);

  /**
   * A version of a photo; empty while it is being made, or if there is no such photo.
   *
   * @throws si.fri.rso.auctions.catalog.exceptions.PhotosBusyException if too many photos are being read
   * @throws si.fri.rso.auctions.catalog.exceptions.PhotoStorageException if Blob Storage does not answer
   */
  Optional<StoredPhoto> find(UUID itemId, UUID photoId, PhotoSize size);
}
