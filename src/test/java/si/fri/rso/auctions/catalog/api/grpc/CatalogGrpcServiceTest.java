package si.fri.rso.auctions.catalog.api.grpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.agroal.api.AgroalDataSource;
import io.grpc.Metadata;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.quarkus.grpc.GrpcClient;
import io.quarkus.grpc.GrpcClientUtils;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.sql.SQLException;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import si.fri.rso.auctions.catalog.support.ItemRows;
import si.fri.rso.auctions.contracts.catalog.v1.CatalogService;
import si.fri.rso.auctions.contracts.catalog.v1.GetItemForAuctionRequest;
import si.fri.rso.auctions.contracts.catalog.v1.ItemForAuction;
import si.fri.rso.auctions.contracts.catalog.v1.ItemStatus;

@QuarkusTest
class CatalogGrpcServiceTest {

  private static final Duration TIMEOUT = Duration.ofSeconds(5);

  @GrpcClient("catalog")
  CatalogService client;

  @Inject AgroalDataSource dataSource;

  @AfterEach
  void cleanUp() throws SQLException {
    ItemRows.deleteAll(dataSource, "avto", "tech");
  }

  @Test
  void returnsItemOfTheTenant() throws SQLException {
    UUID photoId = UUID.randomUUID();
    UUID id = ItemRows.insert(dataSource, "avto", "seller-1", "Golf", "APPROVED", photoId);

    ItemForAuction item = call("avto", id.toString());

    assertEquals(id.toString(), item.getItemId());
    assertEquals("seller-1", item.getSellerId());
    assertEquals("Golf", item.getTitle());
    assertEquals("VEHICLES", item.getCategoryCode());
    assertEquals(ItemStatus.ITEM_STATUS_APPROVED, item.getStatus());
    assertEquals(
        "/catalog/api/v1/items/" + id + "/photos/" + photoId + "/thumbnail", item.getThumbnailUrl());
  }

  @Test
  void missingThumbnailIsEmpty() throws SQLException {
    UUID id = ItemRows.insert(dataSource, "avto", "seller-1", "Golf", "DRAFT", null);

    ItemForAuction item = call("avto", id.toString());

    assertEquals("", item.getThumbnailUrl());
    assertEquals(ItemStatus.ITEM_STATUS_DRAFT, item.getStatus());
  }

  @Test
  void itemOfAnotherTenantIsNotFound() throws SQLException {
    UUID id = ItemRows.insert(dataSource, "tech", "seller-1", "Laptop", "APPROVED", null);

    assertStatus(Status.Code.NOT_FOUND, () -> call("avto", id.toString()));
  }

  @Test
  void unknownItemIsNotFound() {
    assertStatus(Status.Code.NOT_FOUND, () -> call("avto", UUID.randomUUID().toString()));
  }

  @Test
  void malformedItemIdIsInvalidArgument() {
    assertStatus(Status.Code.INVALID_ARGUMENT, () -> call("avto", "not-a-uuid"));
  }

  @Test
  void missingTenantIsInvalidArgument() {
    assertStatus(Status.Code.INVALID_ARGUMENT, () -> call(null, UUID.randomUUID().toString()));
  }

  @Test
  void unknownTenantIsInvalidArgument() {
    assertStatus(Status.Code.INVALID_ARGUMENT, () -> call("unknown", UUID.randomUUID().toString()));
  }

  private ItemForAuction call(String tenantId, String itemId) {
    Metadata headers = new Metadata();
    if (tenantId != null) {
      headers.put(GrpcTenant.HEADER, tenantId);
    }
    return GrpcClientUtils.attachHeaders(client, headers)
        .getItemForAuction(GetItemForAuctionRequest.newBuilder().setItemId(itemId).build())
        .await()
        .atMost(TIMEOUT)
        .getItem();
  }

  private static void assertStatus(Status.Code expected, Runnable call) {
    StatusRuntimeException e = assertThrows(StatusRuntimeException.class, call::run);
    assertEquals(expected, e.getStatus().getCode());
  }
}
