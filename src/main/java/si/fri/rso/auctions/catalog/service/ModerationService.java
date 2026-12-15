package si.fri.rso.auctions.catalog.service;

import java.util.List;
import java.util.UUID;
import si.fri.rso.auctions.catalog.exceptions.BlankRejectionReasonException;
import si.fri.rso.auctions.catalog.exceptions.InvalidItemTransitionException;
import si.fri.rso.auctions.catalog.exceptions.ItemNotFoundException;
import si.fri.rso.auctions.catalog.exceptions.ItemVersionConflictException;
import si.fri.rso.auctions.catalog.exceptions.OwnItemReviewException;
import si.fri.rso.auctions.catalog.lib.dto.Item;
import si.fri.rso.auctions.catalog.lib.dto.ItemRejectRequest;
import si.fri.rso.auctions.catalog.lib.dto.ItemVersionRequest;

/** Review of submitted items by the moderators of the current tenant. */
public interface ModerationService {

  /** Returns the items waiting for review, longest waiting first, without the moderator's own. */
  List<Item> listPending();

  /**
   * Approves a submitted item; it can then be put up for auction.
   *
   * @throws ItemNotFoundException if the tenant has no such item
   * @throws OwnItemReviewException if the moderator is the item's seller
   * @throws InvalidItemTransitionException if the item is not waiting for review
   * @throws ItemVersionConflictException if the item changed since {@code request.version()}
   */
  Item approve(UUID itemId, ItemVersionRequest request);

  /**
   * Rejects a submitted item with a reason for the seller.
   *
   * @throws BlankRejectionReasonException if the reason is only whitespace
   * @throws ItemNotFoundException if the tenant has no such item
   * @throws OwnItemReviewException if the moderator is the item's seller
   * @throws InvalidItemTransitionException if the item is not waiting for review
   * @throws ItemVersionConflictException if the item changed since {@code request.version()}
   */
  Item reject(UUID itemId, ItemRejectRequest request);
}
