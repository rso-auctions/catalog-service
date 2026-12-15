package si.fri.rso.auctions.catalog.api;

import jakarta.annotation.security.RolesAllowed;
import java.util.List;
import java.util.UUID;
import si.fri.rso.auctions.catalog.api.specs.ModerationApiSpec;
import si.fri.rso.auctions.catalog.lib.dto.Item;
import si.fri.rso.auctions.catalog.lib.dto.ItemRejectRequest;
import si.fri.rso.auctions.catalog.lib.dto.ItemVersionRequest;
import si.fri.rso.auctions.catalog.security.Roles;
import si.fri.rso.auctions.catalog.service.ModerationService;

/** REST resource implementing {@link ModerationApiSpec}; every operation needs role moderator. */
@RolesAllowed(Roles.MODERATOR)
public class ModerationResource implements ModerationApiSpec {

  private final ModerationService moderationService;

  public ModerationResource(ModerationService moderationService) {
    this.moderationService = moderationService;
  }

  @Override
  public List<Item> listPending() {
    return moderationService.listPending();
  }

  @Override
  public Item approve(UUID id, ItemVersionRequest request) {
    return moderationService.approve(id, request);
  }

  @Override
  public Item reject(UUID id, ItemRejectRequest request) {
    return moderationService.reject(id, request);
  }
}
