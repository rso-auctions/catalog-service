package si.fri.rso.auctions.catalog.api;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;

import io.agroal.api.AgroalDataSource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.restassured.specification.RequestSpecification;
import jakarta.inject.Inject;
import java.sql.SQLException;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import si.fri.rso.auctions.catalog.security.Roles;
import si.fri.rso.auctions.catalog.support.ItemRows;
import si.fri.rso.auctions.catalog.support.TestTokens;
import si.fri.rso.auctions.catalog.tenancy.TenantRequestFilter;

/** Without Blob Storage only photos fail; items work as before. */
@QuarkusTest
@TestProfile(PhotoStorageDownTest.NothingListens.class)
class PhotoStorageDownTest {

  public static class NothingListens implements QuarkusTestProfile {
    @Override
    public Map<String, String> getConfigOverrides() {
      return Map.of("rso.photos.originals-container", "photos-down", "rso.photos.connection-string", CLOSED_PORT);
    }
  }

  private static final String CLOSED_PORT =
      "DefaultEndpointsProtocol=http;AccountName=a;AccountKey=a2V5;BlobEndpoint=http://127.0.0.1:1/a;";

  @Inject AgroalDataSource dataSource;

  private static RequestSpecification seller() {
    return given()
        .header(TenantRequestFilter.TENANT_HEADER, "avto")
        .auth()
        .oauth2(TestTokens.user().subject("seller-1").tenant("avto").roles(Roles.SELLER).sign());
  }

  @Test
  void onlyPhotosAreUnavailable() throws SQLException {
    UUID photoId = UUID.randomUUID();
    UUID id = ItemRows.insert(dataSource, "avto", "seller-1", "Golf", "DRAFT", null);
    seller()
        .contentType("image/jpeg")
        .body(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0})
        .put("/api/v1/items/" + id + "/photo?version=0")
        .then()
        .statusCode(503)
        .body("code", is("PHOTOS_UNAVAILABLE"));
    seller().get("/api/v1/items/" + id).then().statusCode(200).body("thumbnailUrl", nullValue());
    seller().get("/api/v1/items/" + id + "/photos/" + photoId + "/large").then().statusCode(503);

    UUID withPhoto = ItemRows.insert(dataSource, "avto", "seller-1", "Polo", "DRAFT", photoId);
    seller().delete("/api/v1/items/" + withPhoto).then().statusCode(204);
  }
}
