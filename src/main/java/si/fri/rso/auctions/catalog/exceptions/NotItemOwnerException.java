package si.fri.rso.auctions.catalog.exceptions;

import java.util.UUID;

/** The signed-in user may see the item but is not its seller, so they may not change it. */
public class NotItemOwnerException extends RuntimeException {

  public NotItemOwnerException(UUID itemId) {
    super("Item " + itemId + " belongs to another seller.");
  }
}
