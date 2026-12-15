package si.fri.rso.auctions.catalog.exceptions;

import java.util.UUID;

/** The item changed since the version the request was based on (optimistic locking). */
public class ItemVersionConflictException extends RuntimeException {

  public ItemVersionConflictException(UUID itemId) {
    super("Item " + itemId + " was changed in the meantime; load it again.");
  }
}
