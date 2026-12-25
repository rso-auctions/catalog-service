package si.fri.rso.auctions.catalog.photos;

import java.util.UUID;

/** One photo of one item of one tenant; the tenant is the first part of every blob's name. */
public record PhotoKey(String tenantId, UUID itemId, UUID photoId) {

  /** Name of the original in the container of originals. */
  String original() {
    return tenantId + "/" + itemId + "/" + photoId;
  }

  /** Name of a version in the container the thumbnail function writes to. */
  String version(PhotoSize size) {
    return original() + "/" + size.pathName();
  }
}
