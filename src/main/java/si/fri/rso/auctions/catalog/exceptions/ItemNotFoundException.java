package si.fri.rso.auctions.catalog.exceptions;

import java.util.UUID;

/** The current tenant has no item with the given id. */
public class ItemNotFoundException extends RuntimeException {

  private final UUID itemId;

  public ItemNotFoundException(UUID itemId) {
    super("Item " + itemId + " not found.");
    this.itemId = itemId;
  }

  public UUID getItemId() {
    return itemId;
  }
}
