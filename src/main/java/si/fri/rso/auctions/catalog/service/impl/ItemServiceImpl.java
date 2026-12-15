package si.fri.rso.auctions.catalog.service.impl;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import java.util.List;
import java.util.UUID;
import si.fri.rso.auctions.catalog.exceptions.ItemNotEditableException;
import si.fri.rso.auctions.catalog.exceptions.ItemNotFoundException;
import si.fri.rso.auctions.catalog.exceptions.ItemVersionConflictException;
import si.fri.rso.auctions.catalog.exceptions.NotItemOwnerException;
import si.fri.rso.auctions.catalog.exceptions.UnknownCategoryException;
import si.fri.rso.auctions.catalog.lib.dto.Item;
import si.fri.rso.auctions.catalog.lib.dto.ItemCreateRequest;
import si.fri.rso.auctions.catalog.lib.dto.ItemForAuction;
import si.fri.rso.auctions.catalog.lib.dto.ItemUpdateRequest;
import si.fri.rso.auctions.catalog.mappers.ItemMapper;
import si.fri.rso.auctions.catalog.persistence.CategoryRepository;
import si.fri.rso.auctions.catalog.persistence.ItemRepository;
import si.fri.rso.auctions.catalog.persistence.models.CategoryEntity;
import si.fri.rso.auctions.catalog.persistence.models.ItemEntity;
import si.fri.rso.auctions.catalog.persistence.models.ItemState;
import si.fri.rso.auctions.catalog.security.CurrentUser;
import si.fri.rso.auctions.catalog.security.Roles;
import si.fri.rso.auctions.catalog.service.ItemService;

/**
 * Default implementation of {@link ItemService}. Transactional, so it does not rely on a REST request for its
 * session. Callers outside an HTTP request (gRPC) must set the tenant with {@code TenantScope}; they have no user, so
 * only {@link #getForAuction} suits them.
 */
@ApplicationScoped
@Transactional
public class ItemServiceImpl implements ItemService {

  private final ItemRepository itemRepository;
  private final CategoryRepository categoryRepository;
  private final ItemMapper itemMapper;
  private final CurrentUser currentUser;

  public ItemServiceImpl(
      ItemRepository itemRepository,
      CategoryRepository categoryRepository,
      ItemMapper itemMapper,
      CurrentUser currentUser) {
    this.itemRepository = itemRepository;
    this.categoryRepository = categoryRepository;
    this.itemMapper = itemMapper;
    this.currentUser = currentUser;
  }

  @Override
  public ItemForAuction getForAuction(UUID itemId) {
    return itemRepository
        .findByIdWithCategory(itemId)
        .map(itemMapper::toItemForAuction)
        .orElseThrow(() -> new ItemNotFoundException(itemId));
  }

  @Override
  public Item create(ItemCreateRequest request) {
    ItemEntity item = new ItemEntity();
    item.setSellerId(currentUser.requireId());
    item.setTitle(request.title());
    item.setDescription(request.description());
    item.setCategory(category(request.categoryId()));
    item.setStatus(ItemState.DRAFT);
    itemRepository.persistAndFlush(item);
    return itemMapper.toDto(item);
  }

  @Override
  public Item get(UUID itemId) {
    return itemMapper.toDto(visibleItem(itemId));
  }

  @Override
  public List<Item> listMine() {
    return itemMapper.toDtos(itemRepository.listBySeller(currentUser.requireId()));
  }

  @Override
  public Item update(UUID itemId, ItemUpdateRequest request) {
    ItemEntity item = editableItem(itemId);
    // The entity's own @Version check only catches changes made during this transaction; this one catches changes
    // made since the client loaded the item.
    if (!request.version().equals(item.getVersion())) {
      throw new ItemVersionConflictException(itemId);
    }
    item.setTitle(request.title());
    item.setDescription(request.description());
    item.setCategory(category(request.categoryId()));
    // A rejected item that the seller corrects goes back to draft and has to be submitted again.
    item.setStatus(ItemState.DRAFT);
    itemRepository.flush();
    return itemMapper.toDto(item);
  }

  @Override
  public void delete(UUID itemId) {
    itemRepository.delete(editableItem(itemId));
  }

  /** The item if the current user may see it; otherwise it does not exist for them. */
  private ItemEntity visibleItem(UUID itemId) {
    ItemEntity item =
        itemRepository.findByIdWithCategory(itemId).orElseThrow(() -> new ItemNotFoundException(itemId));
    boolean visible =
        item.getStatus().isPublic() || isOwner(item) || currentUser.hasRole(Roles.MODERATOR);
    if (!visible) {
      throw new ItemNotFoundException(itemId);
    }
    return item;
  }

  /** The item if the current user is its seller and it may still be changed. */
  private ItemEntity editableItem(UUID itemId) {
    ItemEntity item = visibleItem(itemId);
    if (!isOwner(item)) {
      throw new NotItemOwnerException(itemId);
    }
    if (!item.getStatus().isEditableBySeller()) {
      throw new ItemNotEditableException(itemId, item.getStatus());
    }
    return item;
  }

  private boolean isOwner(ItemEntity item) {
    return currentUser.id().map(item.getSellerId()::equals).orElse(false);
  }

  private CategoryEntity category(UUID categoryId) {
    return categoryRepository
        .findByIdOptional(categoryId)
        .orElseThrow(() -> new UnknownCategoryException(categoryId));
  }
}
