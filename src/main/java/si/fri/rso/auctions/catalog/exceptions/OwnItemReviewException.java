package si.fri.rso.auctions.catalog.exceptions;

import java.util.UUID;

/** A moderator who is also a seller may not approve or reject their own item. */
public class OwnItemReviewException extends RuntimeException {

  public OwnItemReviewException(UUID itemId) {
    super("Item " + itemId + " is your own; another moderator has to review it.");
  }
}
