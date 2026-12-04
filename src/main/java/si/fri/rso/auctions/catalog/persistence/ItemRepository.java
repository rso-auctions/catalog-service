package si.fri.rso.auctions.catalog.persistence;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;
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
}
