package si.fri.rso.auctions.catalog.exceptions;

import java.util.UUID;
import si.fri.rso.auctions.catalog.persistence.models.ItemState;

/** The item's life cycle does not allow the requested status change, e.g. approving a draft. */
public class InvalidItemTransitionException extends RuntimeException {

  public InvalidItemTransitionException(UUID itemId, ItemState from, ItemState to) {
    super("Item " + itemId + " is " + from + " and cannot become " + to + ".");
  }
}
