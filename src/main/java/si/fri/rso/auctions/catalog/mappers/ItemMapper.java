package si.fri.rso.auctions.catalog.mappers;

import java.util.List;
import org.mapstruct.IterableMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.Named;
import si.fri.rso.auctions.catalog.lib.dto.CatalogItem;
import si.fri.rso.auctions.catalog.lib.dto.Item;
import si.fri.rso.auctions.catalog.lib.dto.ItemForAuction;
import si.fri.rso.auctions.catalog.lib.dto.PublicItemStatus;
import si.fri.rso.auctions.catalog.mappers.common.CommonMapperConfig;
import si.fri.rso.auctions.catalog.persistence.models.ItemEntity;
import si.fri.rso.auctions.catalog.persistence.models.ItemState;

/** Maps items between the persistence and service representations. */
@Mapper(config = CommonMapperConfig.class, uses = {CategoryMapper.class, PhotoUrls.class, PhotoChecks.class})
public interface ItemMapper {

  @Mapping(target = "categoryCode", source = "category.code")
  @Mapping(target = "thumbnailUrl", source = "entity", qualifiedByName = "thumbnailUrl")
  ItemForAuction toItemForAuction(ItemEntity entity);

  @Mapping(target = "categoryId", source = "category.id")
  @Mapping(target = "categoryCode", source = "category.code")
  @Mapping(target = "thumbnailUrl", source = "entity", qualifiedByName = "thumbnailUrl")
  @Mapping(target = "photoUrl", source = "entity", qualifiedByName = "photoUrl")
  @Mapping(target = "photoCheck", ignore = true)
  Item toDto(ItemEntity entity);

  List<Item> toDtos(List<ItemEntity> entities);

  /** With the outcome of the photo check, which only moderators see. */
  @Named("queued")
  @Mapping(target = "categoryId", source = "category.id")
  @Mapping(target = "categoryCode", source = "category.code")
  @Mapping(target = "thumbnailUrl", source = "entity", qualifiedByName = "thumbnailUrl")
  @Mapping(target = "photoUrl", source = "entity", qualifiedByName = "photoUrl")
  @Mapping(target = "photoCheck", source = "entity", qualifiedByName = "photoCheck")
  Item toQueued(ItemEntity entity);

  @IterableMapping(qualifiedByName = "queued")
  List<Item> toQueue(List<ItemEntity> entities);

  @Mapping(target = "approvedAt", source = "reviewedAt")
  @Mapping(target = "thumbnailUrl", source = "entity", qualifiedByName = "thumbnailUrl")
  @Mapping(target = "photoUrl", source = "entity", qualifiedByName = "photoUrl")
  CatalogItem toCatalogItem(ItemEntity entity);

  List<CatalogItem> toCatalogItems(List<ItemEntity> entities);

  /** Only public items reach the catalog; anything else here is a bug in the query. */
  default PublicItemStatus toPublicStatus(ItemState state) {
    return switch (state) {
      case APPROVED -> PublicItemStatus.APPROVED;
      case IN_AUCTION -> PublicItemStatus.IN_AUCTION;
      case SOLD -> PublicItemStatus.SOLD;
      case DRAFT, PENDING_REVIEW, REJECTED -> throw new IllegalStateException("Item in " + state + " is not public.");
    };
  }
}
