package si.fri.rso.auctions.catalog.exceptions;

import java.util.UUID;
import si.fri.rso.auctions.catalog.persistence.models.ItemState;

/** The seller may change or delete an item only while it is a draft or rejected. */
public class ItemNotEditableException extends RuntimeException {

  public ItemNotEditableException(UUID itemId, ItemState state) {
    super("Item " + itemId + " is " + state + " and can no longer be changed.");
  }
}
