package si.fri.rso.auctions.catalog.lib.dto;

/** How far the automatic check of a photo got. */
public enum PhotoCheckStatus {
  /** The answer is usually there within seconds after the item was submitted. */
  IN_PROGRESS,
  /** Nothing found; the moderator still decides. */
  CLEAR,
  /** Something found, see the concerns. */
  FLAGGED,
  /** The check is not set up, or it did not answer. */
  NOT_CHECKED
}
