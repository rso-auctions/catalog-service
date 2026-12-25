package si.fri.rso.auctions.catalog.api.grpc;

import io.grpc.Status;
import io.quarkus.grpc.GrpcService;
import io.quarkus.grpc.RegisterInterceptor;
import io.smallrye.common.annotation.Blocking;
import io.smallrye.mutiny.Uni;
import java.util.UUID;
import si.fri.rso.auctions.catalog.lib.dto.ItemForAuction;
import si.fri.rso.auctions.catalog.logging.LogContext;
import si.fri.rso.auctions.catalog.service.ItemService;
import si.fri.rso.auctions.catalog.tenancy.TenantScope;
import si.fri.rso.auctions.contracts.catalog.v1.CatalogService;
import si.fri.rso.auctions.contracts.catalog.v1.GetItemForAuctionRequest;
import si.fri.rso.auctions.contracts.catalog.v1.GetItemForAuctionResponse;
import si.fri.rso.auctions.contracts.catalog.v1.ItemStatus;

/**
 * gRPC adapter for {@code rso.auctions.catalog.v1.CatalogService} (contract in the contracts repository). Blocking,
 * because it uses Hibernate ORM, so it runs on a worker thread; the tenant comes from {@link TenantGrpcInterceptor}.
 */
@GrpcService
@RegisterInterceptor(TenantGrpcInterceptor.class)
public class CatalogGrpcService implements CatalogService {

  private final ItemService itemService;
  private final TenantScope tenantScope;

  public CatalogGrpcService(ItemService itemService, TenantScope tenantScope) {
    this.itemService = itemService;
    this.tenantScope = tenantScope;
  }

  @Override
  @Blocking
  public Uni<GetItemForAuctionResponse> getItemForAuction(GetItemForAuctionRequest request) {
    UUID itemId;
    try {
      itemId = UUID.fromString(request.getItemId());
    } catch (IllegalArgumentException e) {
      return fail(Status.INVALID_ARGUMENT.withDescription("item_id must be a UUID."));
    }
    // For the whole call, also for the line about its failure, which is written outside the tenant scope.
    LogContext.put(LogContext.TENANT, GrpcTenant.CURRENT.get());
    LogContext.put(LogContext.REQUEST_ID, GrpcTenant.REQUEST_ID.get());
    // Exceptions (item not found, database down, ...) become gRPC statuses in GrpcExceptionHandlerProvider.
    ItemForAuction item = tenantScope.call(GrpcTenant.CURRENT.get(), () -> itemService.getForAuction(itemId));
    return Uni.createFrom().item(GetItemForAuctionResponse.newBuilder().setItem(toProto(item)).build());
  }

  private static si.fri.rso.auctions.contracts.catalog.v1.ItemForAuction toProto(ItemForAuction item) {
    return si.fri.rso.auctions.contracts.catalog.v1.ItemForAuction.newBuilder()
        .setItemId(item.id().toString())
        .setSellerId(item.sellerId())
        .setTitle(item.title())
        .setCategoryCode(item.categoryCode())
        .setStatus(toProto(item.status()))
        .setThumbnailUrl(item.thumbnailUrl() == null ? "" : item.thumbnailUrl())
        .build();
  }

  private static ItemStatus toProto(si.fri.rso.auctions.catalog.lib.dto.ItemStatus status) {
    return switch (status) {
      case DRAFT -> ItemStatus.ITEM_STATUS_DRAFT;
      case PENDING_REVIEW -> ItemStatus.ITEM_STATUS_PENDING_REVIEW;
      case APPROVED -> ItemStatus.ITEM_STATUS_APPROVED;
      case REJECTED -> ItemStatus.ITEM_STATUS_REJECTED;
      case IN_AUCTION -> ItemStatus.ITEM_STATUS_IN_AUCTION;
      case SOLD -> ItemStatus.ITEM_STATUS_SOLD;
    };
  }

  private static <T> Uni<T> fail(Status status) {
    return Uni.createFrom().failure(status.asRuntimeException());
  }
}
