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

  /**
   * Whether an item may go from this status to {@code target}. The one place that knows the life cycle:
   *
   * <pre>
   * ┌──────── withdraw ────────┐
   * ▼                          │
   * DRAFT ──── submit ────▶ PENDING_REVIEW ──approve──▶ APPROVED ──auction──▶ IN_AUCTION ──sold──▶ SOLD
   * ▲                          │                        ▲                        │
   * └── edit ── REJECTED ◀── reject                     └─────── not sold ───────┘
   * </pre>
   *
   * The auction transitions (an auction scheduled, sold, not sold) will come from auction-service events.
   */
  public boolean canMoveTo(ItemState target) {
    return switch (this) {
      case DRAFT -> target == PENDING_REVIEW;
      case PENDING_REVIEW -> target == APPROVED || target == REJECTED || target == DRAFT;
      case REJECTED -> target == DRAFT;
      case APPROVED -> target == IN_AUCTION;
      case IN_AUCTION -> target == SOLD || target == APPROVED;
      case SOLD -> false;
    };
  }

  /** Whether the seller may still change the item. */
  public boolean isEditableBySeller() {
    return this == DRAFT || this == REJECTED;
  }

  /**
   * Whether the seller may delete the item: while editable, and while approved but not yet in an auction (an item
   * under review has to be withdrawn first).
   */
  public boolean isDeletableBySeller() {
    return isEditableBySeller() || this == APPROVED;
  }

  /** Whether everyone may see the item; drafts and items under review are seen only by the seller and moderators. */
  public boolean isPublic() {
    return this == APPROVED || this == IN_AUCTION || this == SOLD;
  }
}
