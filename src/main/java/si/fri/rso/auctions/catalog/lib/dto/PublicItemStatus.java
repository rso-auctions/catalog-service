package si.fri.rso.auctions.catalog.lib.dto;

import org.eclipse.microprofile.graphql.Description;

/** The statuses in which everyone may see an item; the public catalog offers nothing else. */
@Description("Status of an item in the public catalog.")
public enum PublicItemStatus {
  @Description("Approved by a moderator; can be put up for auction.")
  APPROVED,
  @Description("An auction for it is scheduled or running.")
  IN_AUCTION,
  @Description("Sold in an auction.")
  SOLD
}
