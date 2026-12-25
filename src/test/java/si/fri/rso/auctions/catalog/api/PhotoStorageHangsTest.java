package si.fri.rso.auctions.catalog.api;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.lessThan;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.agroal.api.AgroalDataSource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import jakarta.inject.Inject;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import si.fri.rso.auctions.catalog.security.Roles;
import si.fri.rso.auctions.catalog.support.ItemRows;
import si.fri.rso.auctions.catalog.support.TestTokens;
import si.fri.rso.auctions.catalog.tenancy.TenantRequestFilter;

/** Storage that accepts connections and never answers: the worst case, since nothing fails by itself. */
@QuarkusTest
@TestProfile(PhotoStorageHangsTest.Silent.class)
class PhotoStorageHangsTest {

  public static class Silent implements QuarkusTestProfile {
    @Override
    public Map<String, String> getConfigOverrides() {
      return Map.of(
          "rso.photos.connection-string",
          "DefaultEndpointsProtocol=http;AccountName=a;AccountKey=a2V5;BlobEndpoint=http://127.0.0.1:"
              + silentPort()
              + "/a;");
    }

    private static int silentPort() {
      try {
        ServerSocket server = new ServerSocket(0, 200, InetAddress.getLoopbackAddress());
        List<Socket> open = new ArrayList<>();
        Thread.ofVirtual()
            .start(
                () -> {
                  while (true) {
                    try {
                      open.add(server.accept());
                    } catch (IOException e) {
                      return;
                    }
                  }
                });
        return server.getLocalPort();
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }
  }

  @Inject AgroalDataSource dataSource;

  private static RequestSpecification seller() {
    return given()
        .header(TenantRequestFilter.TENANT_HEADER, "avto")
        .auth()
        .oauth2(TestTokens.user().subject("seller-1").tenant("avto").roles(Roles.SELLER).sign());
  }

  private static Response upload(UUID id) {
    return seller()
        .contentType("image/jpeg")
        .body(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0})
        .put("/api/v1/items/" + id + "/photo?version=0");
  }

  @Test
  void aRequestWaitsOnlyForAWhileAndADeleteNotAtAll() throws SQLException {
    UUID id = ItemRows.insert(dataSource, "avto", "seller-1", "Golf", "DRAFT", null);
    upload(id).then().statusCode(503).body("code", is("PHOTOS_UNAVAILABLE")).time(lessThan(10_000L));

    UUID withPhoto = ItemRows.insert(dataSource, "avto", "seller-1", "Polo", "DRAFT", UUID.randomUUID());
    seller().delete("/api/v1/items/" + withPhoto).then().statusCode(204).time(lessThan(2_000L));
  }

  @Test
  void waitingUploadsAndDownloadsLeaveRoomForEverythingElse() throws Exception {
    UUID id = ItemRows.insert(dataSource, "avto", "seller-1", "Golf", "DRAFT", null);
    try (ExecutorService clients = Executors.newVirtualThreadPerTaskExecutor()) {
      List<Future<Response>> uploads = new ArrayList<>();
      List<Future<Response>> downloads = new ArrayList<>();
      for (int i = 0; i < 12; i++) {
        uploads.add(clients.submit(() -> upload(id)));
      }
      for (int i = 0; i < 50; i++) {
        downloads.add(
            clients.submit(() -> seller().get("/api/v1/items/" + id + "/photos/" + UUID.randomUUID() + "/large")));
      }
      Thread.sleep(1_000);
      seller().get("/api/v1/categories").then().statusCode(200).time(lessThan(2_000L));

      // 8 uploads and 40 downloads at a time; the others are told at once to come back later.
      assertEquals(4, busy(uploads));
      assertEquals(10, busy(downloads));
    }
    upload(id).then().body("code", is("PHOTOS_UNAVAILABLE"));
  }

  private static long busy(List<Future<Response>> answers) throws Exception {
    long busy = 0;
    for (Future<Response> answer : answers) {
      Response response = answer.get();
      assertEquals(503, response.statusCode());
      if ("PHOTOS_BUSY".equals(response.path("code"))) {
        assertEquals("2", response.header("Retry-After"));
        assertTrue(response.time() < 5_000);
        busy++;
      }
    }
    return busy;
  }
}
