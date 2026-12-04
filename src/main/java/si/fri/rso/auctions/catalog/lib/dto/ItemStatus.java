package si.fri.rso.auctions.catalog.lib.dto;

/** Lifecycle of an item in the catalog. Only APPROVED items can go to auction. */
public enum ItemStatus {
  /** Being edited by the seller, not visible to others. */
  DRAFT,
  /** Waiting for a moderator. */
  PENDING_REVIEW,
  /** Approved by a moderator; can be put up for auction. */
  APPROVED,
  /** Rejected by a moderator. */
  REJECTED,
  /** An auction for it is scheduled or running. */
  IN_AUCTION,
  /** Sold in an auction. */
  SOLD
}
