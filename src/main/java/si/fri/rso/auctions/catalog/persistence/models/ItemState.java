package si.fri.rso.auctions.catalog.persistence.models;

/**
 * Status of an item as stored. Separate from the API enum, so renaming an API value never changes stored data; the
 * database allows exactly these values (check constraint ck_items_status).
 */
public enum ItemState {
  DRAFT,
  PENDING_REVIEW,
  APPROVED,
  REJECTED,
  IN_AUCTION,
  SOLD;

  /** Whether the seller may still change or delete the item. */
  public boolean isEditableBySeller() {
    return this == DRAFT || this == REJECTED;
  }

  /** Whether everyone may see the item; drafts and items under review are seen only by the seller and moderators. */
  public boolean isPublic() {
    return this == APPROVED || this == IN_AUCTION || this == SOLD;
  }
}
