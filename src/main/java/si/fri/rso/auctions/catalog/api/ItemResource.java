package si.fri.rso.auctions.catalog.api;

import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.UriInfo;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.jboss.resteasy.reactive.RestResponse;
import si.fri.rso.auctions.catalog.api.specs.ItemApiSpec;
import si.fri.rso.auctions.catalog.lib.dto.Item;
import si.fri.rso.auctions.catalog.lib.dto.ItemCreateRequest;
import si.fri.rso.auctions.catalog.lib.dto.ItemUpdateRequest;
import si.fri.rso.auctions.catalog.lib.dto.ItemVersionRequest;
import si.fri.rso.auctions.catalog.security.Roles;
import si.fri.rso.auctions.catalog.service.ItemService;

/**
 * REST resource implementing {@link ItemApiSpec}. The roles are checked here; whether the user owns the item and may
 * see it, the service decides.
 */
public class ItemResource implements ItemApiSpec {

  private final ItemService itemService;

  @Context UriInfo uriInfo;

  public ItemResource(ItemService itemService) {
    this.itemService = itemService;
  }

  @Override
  @RolesAllowed(Roles.SELLER)
  public RestResponse<Item> create(ItemCreateRequest request) {
    Item item = itemService.create(request);
    URI location = uriInfo.getBaseUriBuilder().path("api/v1/items/{id}").build(item.id());
    return RestResponse.ResponseBuilder.<Item>created(location).entity(item).build();
  }

  @Override
  public Item get(UUID id) {
    return itemService.get(id);
  }

  @Override
  @RolesAllowed(Roles.SELLER)
  public List<Item> listMine() {
    return itemService.listMine();
  }

  @Override
  @RolesAllowed(Roles.SELLER)
  public Item update(UUID id, ItemUpdateRequest request) {
    return itemService.update(id, request);
  }

  @Override
  @RolesAllowed(Roles.SELLER)
  public Item submit(UUID id, ItemVersionRequest request) {
    return itemService.submit(id, request);
  }

  @Override
  @RolesAllowed(Roles.SELLER)
  public Item withdraw(UUID id, ItemVersionRequest request) {
    return itemService.withdraw(id, request);
  }

  @Override
  @RolesAllowed(Roles.SELLER)
  public void delete(UUID id) {
    itemService.delete(id);
  }
}
