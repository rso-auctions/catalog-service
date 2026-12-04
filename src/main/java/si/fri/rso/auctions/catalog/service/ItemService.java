package si.fri.rso.auctions.catalog.service;

import java.util.UUID;
import si.fri.rso.auctions.catalog.exceptions.ItemNotFoundException;
import si.fri.rso.auctions.catalog.lib.dto.ItemForAuction;

/** Business operations on items. */
public interface ItemService {

  /**
   * Returns what auction-service needs to schedule an auction for the item.
   *
   * @throws ItemNotFoundException if the current tenant has no such item
   */
  ItemForAuction getForAuction(UUID itemId);
}
