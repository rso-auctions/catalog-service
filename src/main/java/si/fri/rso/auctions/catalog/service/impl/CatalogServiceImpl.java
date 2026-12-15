package si.fri.rso.auctions.catalog.service.impl;

import io.quarkus.hibernate.orm.panache.PanacheQuery;
import io.quarkus.panache.common.Page;
import io.quarkus.panache.common.Parameters;
import io.quarkus.panache.common.Sort;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import si.fri.rso.auctions.catalog.lib.dto.CatalogItem;
import si.fri.rso.auctions.catalog.lib.dto.CatalogItemPage;
import si.fri.rso.auctions.catalog.lib.dto.CatalogQuery;
import si.fri.rso.auctions.catalog.mappers.ItemMapper;
import si.fri.rso.auctions.catalog.persistence.ItemRepository;
import si.fri.rso.auctions.catalog.persistence.models.ItemEntity;
import si.fri.rso.auctions.catalog.persistence.models.ItemState;
import si.fri.rso.auctions.catalog.service.CatalogService;

/** Default implementation of {@link CatalogService}. Read-only. */
@ApplicationScoped
@Transactional
public class CatalogServiceImpl implements CatalogService {

  private final ItemRepository itemRepository;
  private final ItemMapper itemMapper;

  public CatalogServiceImpl(ItemRepository itemRepository, ItemMapper itemMapper) {
    this.itemRepository = itemRepository;
    this.itemMapper = itemMapper;
  }

  @Override
  public CatalogItemPage browse(CatalogQuery query) {
    EnumSet<ItemState> states = EnumSet.noneOf(ItemState.class);
    query.statuses().forEach(status -> states.add(ItemState.valueOf(status.name())));

    StringBuilder where = new StringBuilder("i.status in :states");
    Parameters parameters = Parameters.with("states", states);
    if (query.categoryCode() != null) {
      where.append(" and i.category.code = :category");
      parameters.and("category", query.categoryCode());
    }
    if (query.search() != null && !query.search().isBlank()) {
      where.append(" and lower(i.title) like :search escape '\\'");
      parameters.and("search", "%" + escapeLike(query.search().strip().toLowerCase(Locale.ROOT)) + "%");
    }

    int total = Math.toIntExact(itemRepository.count("from ItemEntity i where " + where, parameters));
    long offset = (long) query.page() * query.size();
    List<ItemEntity> items = List.of();
    if (offset < total) {
      // Public items always have reviewedAt (approval sets it); id makes the order stable within the same instant.
      PanacheQuery<ItemEntity> found =
          itemRepository
              .find(
                  "from ItemEntity i join fetch i.category where " + where,
                  Sort.descending("i.reviewedAt").and("i.id"),
                  parameters)
              .page(Page.of(query.page(), query.size()));
      items = found.list();
    }
    int totalPages = (int) ((total + (long) query.size() - 1) / query.size());
    return new CatalogItemPage(
        itemMapper.toCatalogItems(items),
        query.page(),
        query.size(),
        total,
        totalPages,
        (long) query.page() + 1 < totalPages);
  }

  @Override
  public Optional<CatalogItem> findPublic(UUID itemId) {
    return itemRepository
        .findByIdWithCategory(itemId)
        .filter(item -> item.getStatus().isPublic())
        .map(itemMapper::toCatalogItem);
  }

  /** Makes % and _ in the search text match themselves. */
  private static String escapeLike(String text) {
    return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
  }
}
