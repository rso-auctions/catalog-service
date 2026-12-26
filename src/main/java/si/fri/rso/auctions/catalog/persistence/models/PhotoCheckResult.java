package si.fri.rso.auctions.catalog.persistence.models;

/** Outcome of the automatic check of an item's photo; while there is none, the check has not finished. */
public enum PhotoCheckResult {
  CLEAR,
  FLAGGED,
  NOT_CHECKED
}
