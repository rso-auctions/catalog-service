package si.fri.rso.auctions.catalog.service.impl;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Event;
import jakarta.transaction.Transactional;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import si.fri.rso.auctions.catalog.exceptions.ItemNotEditableException;
import si.fri.rso.auctions.catalog.exceptions.ItemNotFoundException;
import si.fri.rso.auctions.catalog.exceptions.NotItemOwnerException;
import si.fri.rso.auctions.catalog.exceptions.UnknownCategoryException;
import si.fri.rso.auctions.catalog.lib.dto.Item;
import si.fri.rso.auctions.catalog.lib.dto.ItemCreateRequest;
import si.fri.rso.auctions.catalog.lib.dto.ItemForAuction;
import si.fri.rso.auctions.catalog.lib.dto.ItemUpdateRequest;
import si.fri.rso.auctions.catalog.lib.dto.ItemVersionRequest;
import si.fri.rso.auctions.catalog.mappers.ItemMapper;
import si.fri.rso.auctions.catalog.persistence.CategoryRepository;
import si.fri.rso.auctions.catalog.persistence.ItemRepository;
import si.fri.rso.auctions.catalog.persistence.models.CategoryEntity;
import si.fri.rso.auctions.catalog.persistence.models.ItemEntity;
import si.fri.rso.auctions.catalog.persistence.models.ItemState;
import si.fri.rso.auctions.catalog.photocheck.PhotoSubmitted;
import si.fri.rso.auctions.catalog.security.CurrentUser;
import si.fri.rso.auctions.catalog.security.Roles;
import si.fri.rso.auctions.catalog.photos.PhotoKey;
import si.fri.rso.auctions.catalog.photos.PhotoRemoved;
import si.fri.rso.auctions.catalog.service.ItemService;
import si.fri.rso.auctions.catalog.tenancy.TenantContext;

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
  private final TenantContext tenantContext;
  private final Event<PhotoRemoved> photoRemovedEvent;
  private final Event<PhotoSubmitted> photoSubmittedEvent;

  public ItemServiceImpl(
      ItemRepository itemRepository,
      CategoryRepository categoryRepository,
      ItemMapper itemMapper,
      CurrentUser currentUser,
      TenantContext tenantContext,
      Event<PhotoRemoved> photoRemovedEvent,
      Event<PhotoSubmitted> photoSubmittedEvent) {
    this.itemRepository = itemRepository;
    this.categoryRepository = categoryRepository;
    this.itemMapper = itemMapper;
    this.currentUser = currentUser;
    this.tenantContext = tenantContext;
    this.photoRemovedEvent = photoRemovedEvent;
    this.photoSubmittedEvent = photoSubmittedEvent;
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
    ItemEntity item = editableItem(itemId, request.version());
    item.setTitle(request.title());
    item.setDescription(request.description());
    item.setCategory(category(request.categoryId()));
    return corrected(item);
  }

  @Override
  public void requireEditable(UUID itemId, long version) {
    editableItem(itemId, version);
  }

  @Override
  public Item setPhoto(UUID itemId, long version, UUID photoId) {
    ItemEntity item = editableItem(itemId, version);
    photoRemoved(item);
    item.setPhotoId(photoId);
    return corrected(item);
  }

  @Override
  public Item submit(UUID itemId, ItemVersionRequest request) {
    ItemEntity item = ownItem(itemId);
    item.submit(request.version(), Instant.now());
    itemRepository.flush();
    if (item.needsPhotoCheck()) {
      photoSubmittedEvent.fire(new PhotoSubmitted(photoKey(item)));
    }
    return itemMapper.toDto(item);
  }

  @Override
  public Item withdraw(UUID itemId, ItemVersionRequest request) {
    ItemEntity item = ownItem(itemId);
    item.withdraw(request.version());
    itemRepository.flush();
    return itemMapper.toDto(item);
  }

  @Override
  public void delete(UUID itemId) {
    ItemEntity item = ownItem(itemId);
    if (!item.getStatus().isDeletableBySeller()) {
      throw new ItemNotEditableException(itemId, item.getStatus());
    }
    itemRepository.delete(item);
    photoRemoved(item);
  }

  /** Has the item's photo, if any, deleted when this transaction commits. */
  private void photoRemoved(ItemEntity item) {
    if (item.getPhotoId() != null) {
      photoRemovedEvent.fire(new PhotoRemoved(photoKey(item)));
    }
  }

  private PhotoKey photoKey(ItemEntity item) {
    return new PhotoKey(tenantContext.getTenantId().orElseThrow(), item.getId(), item.getPhotoId());
  }

  /** A rejected item that the seller corrects goes back to draft and has to be submitted again. */
  private Item corrected(ItemEntity item) {
    if (item.getStatus() == ItemState.REJECTED) {
      item.moveTo(ItemState.DRAFT);
    }
    itemRepository.flush();
    return itemMapper.toDto(item);
  }

  /** The item if the current user is its seller, may change it, and has seen its latest version. */
  private ItemEntity editableItem(UUID itemId, long version) {
    ItemEntity item = ownItem(itemId);
    if (!item.getStatus().isEditableBySeller()) {
      throw new ItemNotEditableException(itemId, item.getStatus());
    }
    item.requireVersion(version);
    return item;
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

  /** The item if the current user is its seller. */
  private ItemEntity ownItem(UUID itemId) {
    ItemEntity item = visibleItem(itemId);
    if (!isOwner(item)) {
      throw new NotItemOwnerException(itemId);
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
