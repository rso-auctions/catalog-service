package si.fri.rso.auctions.catalog.persistence;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import si.fri.rso.auctions.catalog.persistence.models.ItemEntity;

/** Repository for {@link ItemEntity}. */
@ApplicationScoped
public class ItemRepository implements PanacheRepositoryBase<ItemEntity, UUID> {

  /** Returns the item with its category loaded in the same query. */
  public Optional<ItemEntity> findByIdWithCategory(UUID id) {
    return find("from ItemEntity i join fetch i.category where i.id = ?1", id).firstResultOptional();
  }

  /** Returns the seller's items with their categories, most recently changed first. */
  public List<ItemEntity> listBySeller(String sellerId) {
    return find(
            "from ItemEntity i join fetch i.category where i.sellerId = ?1 order by i.updatedAt desc, i.id",
            sellerId)
        .list();
  }
}
