package si.fri.rso.auctions.catalog.api;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import com.azure.core.util.BinaryData;
import com.azure.storage.blob.BlobContainerClient;
import com.azure.storage.blob.BlobServiceClientBuilder;
import com.azure.storage.blob.models.BlobHttpHeaders;
import io.agroal.api.AgroalDataSource;
import io.quarkus.arc.ClientProxy;
import io.quarkus.test.junit.QuarkusMock;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.specification.RequestSpecification;
import jakarta.inject.Inject;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.locks.LockSupport;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import si.fri.rso.auctions.catalog.photos.PhotoKey;
import si.fri.rso.auctions.catalog.photos.PhotoStore;
import si.fri.rso.auctions.catalog.photos.PhotoType;
import si.fri.rso.auctions.catalog.security.Roles;
import si.fri.rso.auctions.catalog.support.ItemRows;
import si.fri.rso.auctions.catalog.support.TestTokens;
import si.fri.rso.auctions.catalog.tenancy.TenantRequestFilter;

/** Against Azurite; the test plays the thumbnail function. */
@QuarkusTest
class PhotoResourceTest {

  private static final String SELLER = "seller-1";
  private static final byte[] JPEG = image((byte) 0xFF, (byte) 0xD8, (byte) 0xFF);

  @Inject AgroalDataSource dataSource;
  @Inject PhotoStore photoStore;

  @ConfigProperty(name = "rso.photos.connection-string")
  String connectionString;

  private BlobContainerClient originals;
  private BlobContainerClient versions;

  @BeforeEach
  void cleanUp() throws SQLException {
    ItemRows.deleteAll(dataSource, "avto", "tech");
    var storage = new BlobServiceClientBuilder().connectionString(connectionString).buildClient();
    originals = storage.getBlobContainerClient("photos");
    versions = storage.getBlobContainerClient("photo-versions");
    for (BlobContainerClient container : List.of(originals, versions)) {
      container.createIfNotExists();
      container.listBlobs().forEach(blob -> container.getBlobClient(blob.getName()).delete());
    }
  }

  private static byte[] image(byte... start) {
    return Arrays.copyOf(start, 2000);
  }

  private static RequestSpecification as(String subject) {
    return given()
        .header(TenantRequestFilter.TENANT_HEADER, "avto")
        .auth()
        .oauth2(TestTokens.user().subject(subject).tenant("avto").roles(Roles.SELLER).sign());
  }

  private static RequestSpecification anonymous(String tenant) {
    return given().header(TenantRequestFilter.TENANT_HEADER, tenant);
  }

  private static RequestSpecification photo(String subject, int version) {
    return as(subject).contentType("image/jpeg").queryParam("version", version).body(JPEG);
  }

  private static String path(Object itemId) {
    return "/api/v1/items/" + itemId + "/photo";
  }

  private static String draft() {
    return as(SELLER)
        .contentType(ContentType.JSON)
        .body(Map.of("title", "Golf", "categoryId", ItemRows.VEHICLES))
        .post("/api/v1/items")
        .then()
        .statusCode(201)
        .extract()
        .path("id");
  }

  private List<String> names(BlobContainerClient container) {
    return container.listBlobs().stream().map(blob -> blob.getName()).toList();
  }

  /** What the function does after an upload. */
  private void makeVersions() {
    for (String original : names(originals)) {
      for (String size : List.of("thumbnail", "large")) {
        versions
            .getBlobClient(original + "/" + size)
            .upload(BinaryData.fromBytes(size.getBytes(StandardCharsets.UTF_8)), true);
        versions
            .getBlobClient(original + "/" + size)
            .setHttpHeaders(new BlobHttpHeaders().setContentType("image/webp"));
      }
    }
  }

  /** URLs in answers start with the service's root path, which REST Assured adds on its own. */
  private static String withoutRoot(String url) {
    return url.substring("/catalog".length());
  }

  @Test
  void storesTheOriginalAndServesTheVersionsOnceTheyAreMade() {
    String id = draft();
    var item =
        photo(SELLER, 0)
            .put(path(id))
            .then()
            .statusCode(200)
            .body("version", is(1))
            .body("thumbnailUrl", startsWith("/catalog/api/v1/items/" + id + "/photos/"))
            .extract();
    String name = names(originals).getFirst();
    assertEquals(1, names(originals).size());
    assertEquals("avto/" + id, name.substring(0, name.lastIndexOf('/')));
    assertArrayEquals(JPEG, originals.getBlobClient(name).downloadContent().toBytes());

    String thumbnail = withoutRoot(item.path("thumbnailUrl"));
    anonymous("avto")
        .get(thumbnail)
        .then()
        .statusCode(404)
        .header("Cache-Control", "no-store")
        .body("code", is("PHOTO_NOT_READY"));
    makeVersions();
    anonymous("avto")
        .get(thumbnail)
        .then()
        .statusCode(200)
        .contentType("image/webp")
        .header("Content-Length", "9")
        .header("Cache-Control", containsString("immutable"))
        .header("X-Content-Type-Options", "nosniff")
        .body(is("thumbnail"));
    anonymous("avto").get(withoutRoot(item.path("photoUrl"))).then().statusCode(200).body(is("large"));
    // Another tenant's host never reaches the photo, even with its address.
    anonymous("tech").get(thumbnail).then().statusCode(404);
    // The original has no address.
    anonymous("avto").get(thumbnail.replace("/thumbnail", "/original")).then().statusCode(404);
  }

  @Test
  void aNewPhotoReplacesTheOldOneAndDeletingTheItemRemovesIt() {
    String id = draft();
    String first = photo(SELLER, 0).put(path(id)).then().statusCode(200).extract().path("thumbnailUrl");
    makeVersions();
    String second = photo(SELLER, 1).put(path(id)).then().statusCode(200).extract().path("thumbnailUrl");
    assertNotEquals(first, second);
    eventually(1, originals);
    eventually(0, versions);

    as(SELLER).delete("/api/v1/items/" + id).then().statusCode(204);
    eventually(0, originals);
  }

  /** Unused files are deleted in the background. */
  private void eventually(int count, BlobContainerClient container) {
    long end = System.nanoTime() + Duration.ofSeconds(5).toNanos();
    while (names(container).size() != count && System.nanoTime() < end) {
      LockSupport.parkNanos(Duration.ofMillis(50).toNanos());
    }
    assertEquals(count, names(container).size());
  }

  /** Between the check and the change of the item, another request changes it. */
  @Test
  void aPhotoThatLosesTheRaceIsDeletedAgain() throws SQLException {
    UUID id = ItemRows.insert(dataSource, "avto", SELLER, "Golf", "DRAFT", null);
    PhotoStore store = ClientProxy.unwrap(photoStore);
    List<PhotoKey> discarded = new CopyOnWriteArrayList<>();
    QuarkusMock.installMockForType(
        new PhotoStore() {
          @Override
          public void save(PhotoKey key, byte[] content, PhotoType type) {
            store.save(key, content, type);
            as(SELLER)
                .contentType(ContentType.JSON)
                .body(Map.of("title", "Golf 2", "categoryId", ItemRows.VEHICLES, "version", 0))
                .put("/api/v1/items/" + id)
                .then()
                .statusCode(200);
          }

          @Override
          public void discard(PhotoKey key) {
            discarded.add(key);
            store.discard(key);
          }
        },
        PhotoStore.class);

    photo(SELLER, 0).put(path(id)).then().statusCode(409).body("code", is("VERSION_CONFLICT"));
    assertEquals(1, discarded.size());
    eventually(0, originals);
    as(SELLER).get("/api/v1/items/" + id).then().body("title", is("Golf 2")).body("photoUrl", nullValue());
  }

  @Test
  void aNewPhotoOfARejectedItemMakesItADraft() throws SQLException {
    UUID id = ItemRows.insert(dataSource, "avto", SELLER, "Rejected", "REJECTED", null);
    photo(SELLER, 0).put(path(id)).then().statusCode(200).body("status", is("DRAFT"));
  }

  @Test
  void refusedUploadsLeaveNothingInStorage() throws SQLException {
    String id = draft();
    photo("seller-2", 0).put(path(id)).then().statusCode(404).body("code", is("ITEM_NOT_FOUND"));
    photo(SELLER, 7).put(path(id)).then().statusCode(409).body("code", is("VERSION_CONFLICT"));
    UUID approved = ItemRows.insert(dataSource, "avto", SELLER, "Approved", "APPROVED", null);
    photo(SELLER, 0).put(path(approved)).then().statusCode(409).body("code", is("ITEM_NOT_EDITABLE"));
    photo("seller-2", 0).put(path(approved)).then().statusCode(403).body("code", is("NOT_ITEM_OWNER"));
    anonymous("avto").contentType("image/jpeg").body(JPEG).put(path(id) + "?version=0").then().statusCode(401);
    as(SELLER).contentType("image/jpeg").body(JPEG).put(path(id)).then().statusCode(400);
    assertEquals(List.of(), names(originals));
    as(SELLER).get("/api/v1/items/" + id).then().body("thumbnailUrl", nullValue());
  }

  @Test
  void acceptsOnlyImagesByContentAndOnlyUpToTheLimit() {
    String id = draft();
    as(SELLER)
        .contentType("image/jpeg")
        .queryParam("version", 0)
        .body("<script>".getBytes(StandardCharsets.UTF_8))
        .put(path(id))
        .then()
        .statusCode(400)
        .body("code", is("INVALID_PHOTO"));
    as(SELLER)
        .contentType("image/jpeg")
        .queryParam("version", 0)
        .body(Arrays.copyOf(JPEG, 5 * 1024 * 1024 + 1))
        .put(path(id))
        .then()
        .statusCode(400)
        .body("message", containsString("5 MB"));
    as(SELLER).contentType("image/gif").body(JPEG).put(path(id) + "?version=0").then().statusCode(415);
    as(SELLER)
        .contentType("image/webp")
        .queryParam("version", 0)
        .body(image("RIFFxxxxWEBP".getBytes(StandardCharsets.US_ASCII)))
        .put(path(id))
        .then()
        .statusCode(200)
        .body("photoUrl", notNullValue());
  }
}
