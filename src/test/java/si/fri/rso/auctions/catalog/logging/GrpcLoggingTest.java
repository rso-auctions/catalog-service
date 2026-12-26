package si.fri.rso.auctions.catalog.logging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.grpc.Metadata;
import io.grpc.StatusRuntimeException;
import io.quarkus.grpc.GrpcClient;
import io.quarkus.grpc.GrpcClientUtils;
import io.quarkus.test.junit.QuarkusMock;
import io.quarkus.test.junit.QuarkusTest;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.LogRecord;
import org.jboss.logmanager.ExtHandler;
import org.jboss.logmanager.ExtLogRecord;
import org.jboss.logmanager.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import si.fri.rso.auctions.catalog.service.impl.ItemServiceImpl;
import si.fri.rso.auctions.contracts.catalog.v1.CatalogService;
import si.fri.rso.auctions.contracts.catalog.v1.GetItemForAuctionRequest;

/** The line about a failed gRPC call names the tenant and the HTTP request that auction-service was answering. */
@QuarkusTest
class GrpcLoggingTest {

  private static final Metadata.Key<String> TENANT = Metadata.Key.of("x-tenant-id", Metadata.ASCII_STRING_MARSHALLER);
  private static final Metadata.Key<String> REQUEST =
      Metadata.Key.of("x-request-id", Metadata.ASCII_STRING_MARSHALLER);

  @GrpcClient("catalog")
  CatalogService client;

  private final List<Map<String, String>> contexts = new CopyOnWriteArrayList<>();
  private final ExtHandler handler =
      new ExtHandler() {
        @Override
        public void publish(LogRecord record) {
          contexts.add(ExtLogRecord.wrap(record).getMdcCopy());
        }
      };
  private final Logger logger = Logger.getLogger("si.fri.rso.auctions.catalog.api.grpc");

  @BeforeEach
  void listen() {
    logger.addHandler(handler);
  }

  @AfterEach
  void stopListening() {
    logger.removeHandler(handler);
  }

  @Test
  void aFailureIsLoggedWithTenantAndRequestId() {
    // Without its repositories the service fails with an exception nobody expects.
    QuarkusMock.installMockForType(new ItemServiceImpl(null, null, null, null, null, null, null), ItemServiceImpl.class);
    String requestId = UUID.randomUUID().toString();
    Metadata headers = new Metadata();
    headers.put(TENANT, "avto");
    headers.put(REQUEST, requestId);

    assertThrows(
        StatusRuntimeException.class,
        () ->
            GrpcClientUtils.attachHeaders(client, headers)
                .getItemForAuction(
                    GetItemForAuctionRequest.newBuilder().setItemId(UUID.randomUUID().toString()).build())
                .await()
                .atMost(Duration.ofSeconds(5)));

    assertEquals(1, contexts.size());
    assertEquals("avto", contexts.getFirst().get(LogContext.TENANT));
    assertEquals(requestId, contexts.getFirst().get(LogContext.REQUEST_ID));
  }
}
