package si.fri.rso.auctions.catalog.persistence;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import si.fri.rso.auctions.catalog.lib.dto.PhotoConcern;
import si.fri.rso.auctions.catalog.persistence.models.ItemEntity;
import si.fri.rso.auctions.catalog.persistence.models.ItemState;
import si.fri.rso.auctions.catalog.persistence.models.PhotoCheckResult;

/** Repository for {@link ItemEntity}. */
@ApplicationScoped
public class ItemRepository implements PanacheRepositoryBase<ItemEntity, UUID> {

  /** Returns the item with its category loaded in the same query. */
  public Optional<ItemEntity> findByIdWithCategory(UUID id) {
    return find("from ItemEntity i join fetch i.category where i.id = ?1", id).firstResultOptional();
  }

  /** Returns the items waiting for review with their categories, longest waiting first, except one seller's. */
  public List<ItemEntity> listPendingReviewExceptSeller(String sellerId) {
    return find(
            "from ItemEntity i join fetch i.category where i.status = ?1 and i.sellerId <> ?2"
                + " order by i.submittedAt, i.id",
            ItemState.PENDING_REVIEW,
            sellerId)
        .list();
  }

  /** Returns the seller's items with their categories, most recently changed first. */
  public List<ItemEntity> listBySeller(String sellerId) {
    return find(
            "from ItemEntity i join fetch i.category where i.sellerId = ?1 order by i.updatedAt desc, i.id",
            sellerId)
        .list();
  }

  /**
   * Stores the outcome of the check, if the item still waits for review with this photo. Leaves the item's version as
   * it is: the moderator who already has the item on screen can still decide about it. A failed check does not replace
   * what another one found (two run at once if the item is withdrawn and submitted again meanwhile).
   *
   * @return whether it was stored
   */
  public boolean savePhotoCheck(UUID itemId, UUID photoId, PhotoCheckResult result, Set<PhotoConcern> concerns) {
    String names = concerns.stream().sorted().map(Enum::name).collect(Collectors.joining(","));
    String unlessFound =
        result == PhotoCheckResult.NOT_CHECKED
            ? " and (photoCheck is null or checkedPhotoId is null or checkedPhotoId <> photoId)"
            : "";
    int updated =
        update(
            "photoCheck = ?1, photoConcerns = ?2, checkedPhotoId = ?4 where id = ?3 and photoId = ?4 and status = ?5"
                + unlessFound,
            result,
            names.isEmpty() ? null : names,
            itemId,
            photoId,
            ItemState.PENDING_REVIEW);
    return updated > 0;
  }
}
