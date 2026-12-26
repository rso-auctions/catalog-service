package si.fri.rso.auctions.catalog.lib.dto;

/** What the automatic check may find in a photo. */
public enum PhotoConcern {
  HATE,
  SELF_HARM,
  SEXUAL,
  VIOLENCE,
  /** A category the check added after this service was written. */
  OTHER
}
