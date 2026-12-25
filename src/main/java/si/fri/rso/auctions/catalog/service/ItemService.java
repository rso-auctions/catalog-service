package si.fri.rso.auctions.catalog.service;

import java.util.List;
import java.util.UUID;
import si.fri.rso.auctions.catalog.exceptions.InvalidItemTransitionException;
import si.fri.rso.auctions.catalog.exceptions.ItemNotEditableException;
import si.fri.rso.auctions.catalog.exceptions.ItemNotFoundException;
import si.fri.rso.auctions.catalog.exceptions.ItemVersionConflictException;
import si.fri.rso.auctions.catalog.exceptions.NotItemOwnerException;
import si.fri.rso.auctions.catalog.exceptions.UnknownCategoryException;
import si.fri.rso.auctions.catalog.lib.dto.Item;
import si.fri.rso.auctions.catalog.lib.dto.ItemCreateRequest;
import si.fri.rso.auctions.catalog.lib.dto.ItemForAuction;
import si.fri.rso.auctions.catalog.lib.dto.ItemUpdateRequest;
import si.fri.rso.auctions.catalog.lib.dto.ItemVersionRequest;

/**
 * Business operations on items, in the current tenant and on behalf of the current user. An item the user may not
 * see (a draft or an item under review of another seller) is treated as missing.
 */
public interface ItemService {

  /**
   * Returns what auction-service needs to schedule an auction for the item.
   *
   * @throws ItemNotFoundException if the current tenant has no such item
   */
  ItemForAuction getForAuction(UUID itemId);

  /**
   * Creates a draft item of the signed-in seller.
   *
   * @throws UnknownCategoryException if the tenant has no such category
   */
  Item create(ItemCreateRequest request);

  /**
   * Returns the item if the user may see it: public items to everyone, the others to their seller and moderators.
   *
   * @throws ItemNotFoundException if there is no such item or the user may not see it
   */
  Item get(UUID itemId);

  /** Returns the signed-in seller's items, most recently changed first. */
  List<Item> listMine();

  /**
   * Replaces title, description and category of the seller's draft or rejected item; a rejected item becomes a draft
   * again.
   *
   * @throws ItemNotFoundException if there is no such item or the user may not see it
   * @throws NotItemOwnerException if the user sees the item but is not its seller
   * @throws ItemNotEditableException if the item is neither a draft nor rejected
   * @throws ItemVersionConflictException if the item changed since {@code request.version()}
   * @throws UnknownCategoryException if the tenant has no such category
   */
  Item update(UUID itemId, ItemUpdateRequest request);

  /**
   * Checks that the signed-in seller could change the item now; throws like {@link #update} otherwise.
   *
   * @param version the item's version the change is based on
   */
  void requireEditable(UUID itemId, long version);

  /** Gives the item an already stored photo; throws like {@link #update}. The photo it had is deleted. */
  Item setPhoto(UUID itemId, long version, UUID photoId);

  /**
   * Submits the seller's draft for review by a moderator.
   *
   * @throws ItemNotFoundException if there is no such item or the user may not see it
   * @throws NotItemOwnerException if the user sees the item but is not its seller
   * @throws InvalidItemTransitionException if the item is not a draft
   * @throws ItemVersionConflictException if the item changed since {@code request.version()}
   */
  Item submit(UUID itemId, ItemVersionRequest request);

  /**
   * Takes the seller's item out of the moderation queue, back to a draft.
   *
   * @throws ItemNotFoundException if there is no such item or the user may not see it
   * @throws NotItemOwnerException if the user sees the item but is not its seller
   * @throws InvalidItemTransitionException if the item is not waiting for review
   * @throws ItemVersionConflictException if the item changed since {@code request.version()}
   */
  Item withdraw(UUID itemId, ItemVersionRequest request);

  /**
   * Deletes the seller's item while it is a draft, rejected, or approved but not in an auction.
   *
   * @throws ItemNotFoundException if there is no such item or the user may not see it
   * @throws NotItemOwnerException if the user sees the item but is not its seller
   * @throws ItemNotEditableException if the item is under review, in an auction or sold
   */
  void delete(UUID itemId);
}
