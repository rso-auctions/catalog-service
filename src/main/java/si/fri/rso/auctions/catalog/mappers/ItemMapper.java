package si.fri.rso.auctions.catalog.mappers;

import java.util.List;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import si.fri.rso.auctions.catalog.lib.dto.Item;
import si.fri.rso.auctions.catalog.lib.dto.ItemForAuction;
import si.fri.rso.auctions.catalog.mappers.common.CommonMapperConfig;
import si.fri.rso.auctions.catalog.persistence.models.ItemEntity;

/** Maps items between the persistence and service representations. */
@Mapper(config = CommonMapperConfig.class)
public interface ItemMapper {

  @Mapping(target = "categoryCode", source = "category.code")
  ItemForAuction toItemForAuction(ItemEntity entity);

  @Mapping(target = "categoryId", source = "category.id")
  @Mapping(target = "categoryCode", source = "category.code")
  Item toDto(ItemEntity entity);

  List<Item> toDtos(List<ItemEntity> entities);
}
