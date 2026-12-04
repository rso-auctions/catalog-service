package si.fri.rso.auctions.catalog.service.impl;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import java.util.UUID;
import si.fri.rso.auctions.catalog.exceptions.ItemNotFoundException;
import si.fri.rso.auctions.catalog.lib.dto.ItemForAuction;
import si.fri.rso.auctions.catalog.mappers.ItemMapper;
import si.fri.rso.auctions.catalog.persistence.ItemRepository;
import si.fri.rso.auctions.catalog.service.ItemService;

/**
 * Default implementation of {@link ItemService}. Transactional, so it does not rely on a REST request for its
 * session. Callers outside an HTTP request (gRPC) must set the tenant with {@code TenantScope}.
 */
@ApplicationScoped
@Transactional
public class ItemServiceImpl implements ItemService {

  private final ItemRepository itemRepository;
  private final ItemMapper itemMapper;

  public ItemServiceImpl(ItemRepository itemRepository, ItemMapper itemMapper) {
    this.itemRepository = itemRepository;
    this.itemMapper = itemMapper;
  }

  @Override
  public ItemForAuction getForAuction(UUID itemId) {
    return itemRepository
        .findByIdWithCategory(itemId)
        .map(itemMapper::toItemForAuction)
        .orElseThrow(() -> new ItemNotFoundException(itemId));
  }
}
