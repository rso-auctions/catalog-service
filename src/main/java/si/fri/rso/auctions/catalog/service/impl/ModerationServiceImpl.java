package si.fri.rso.auctions.catalog.service.impl;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import si.fri.rso.auctions.catalog.exceptions.BlankRejectionReasonException;
import si.fri.rso.auctions.catalog.exceptions.ItemNotFoundException;
import si.fri.rso.auctions.catalog.exceptions.OwnItemReviewException;
import si.fri.rso.auctions.catalog.lib.dto.Item;
import si.fri.rso.auctions.catalog.lib.dto.ItemRejectRequest;
import si.fri.rso.auctions.catalog.lib.dto.ItemVersionRequest;
import si.fri.rso.auctions.catalog.mappers.ItemMapper;
import si.fri.rso.auctions.catalog.persistence.ItemRepository;
import si.fri.rso.auctions.catalog.persistence.models.ItemEntity;
import si.fri.rso.auctions.catalog.security.CurrentUser;
import si.fri.rso.auctions.catalog.service.ModerationService;

/** Default implementation of {@link ModerationService}; the role is checked by the resource. */
@ApplicationScoped
@Transactional
public class ModerationServiceImpl implements ModerationService {

  /** Whitespace and Unicode space separators at either end. */
  private static final Pattern EDGE_SPACE = Pattern.compile("^[\\s\\p{Z}]+|[\\s\\p{Z}]+$");

  private final ItemRepository itemRepository;
  private final ItemMapper itemMapper;
  private final CurrentUser currentUser;

  public ModerationServiceImpl(ItemRepository itemRepository, ItemMapper itemMapper, CurrentUser currentUser) {
    this.itemRepository = itemRepository;
    this.itemMapper = itemMapper;
    this.currentUser = currentUser;
  }

  @Override
  public List<Item> listPending() {
    // Without the moderator's own items, which another moderator has to review.
    return itemMapper.toQueue(itemRepository.listPendingReviewExceptSeller(currentUser.requireId()));
  }

  @Override
  public Item approve(UUID itemId, ItemVersionRequest request) {
    ItemEntity item = reviewableItem(itemId);
    item.approve(currentUser.requireId(), request.version(), Instant.now());
    itemRepository.flush();
    return itemMapper.toDto(item);
  }

  @Override
  public Item reject(UUID itemId, ItemRejectRequest request) {
    ItemEntity item = reviewableItem(itemId);
    // Bean Validation's @NotBlank trims only ASCII whitespace; this also takes Unicode spaces such as U+00A0.
    String reason = EDGE_SPACE.matcher(request.reason()).replaceAll("");
    if (reason.isEmpty()) {
      throw new BlankRejectionReasonException();
    }
    item.reject(currentUser.requireId(), reason, request.version(), Instant.now());
    itemRepository.flush();
    return itemMapper.toDto(item);
  }

  /** The item if the current moderator may review it; the entity checks its status and version. */
  private ItemEntity reviewableItem(UUID itemId) {
    ItemEntity item =
        itemRepository.findByIdWithCategory(itemId).orElseThrow(() -> new ItemNotFoundException(itemId));
    if (item.getSellerId().equals(currentUser.requireId())) {
      throw new OwnItemReviewException(itemId);
    }
    return item;
  }
}
