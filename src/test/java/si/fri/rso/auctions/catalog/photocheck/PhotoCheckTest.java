package si.fri.rso.auctions.catalog.photocheck;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.azure.core.util.BinaryData;
import com.azure.storage.blob.BlobServiceClientBuilder;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.agroal.api.AgroalDataSource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;
import io.restassured.specification.RequestSpecification;
import jakarta.inject.Inject;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import si.fri.rso.auctions.catalog.security.Roles;
import si.fri.rso.auctions.catalog.support.ItemRows;
import si.fri.rso.auctions.catalog.support.TestTokens;
import si.fri.rso.auctions.catalog.tenancy.TenantRegistry;
import si.fri.rso.auctions.catalog.tenancy.TenantRequestFilter;

/**
 * From submitting an item to the moderator's hint. The photo's content tells the stand-in for Content Safety how to
 * answer; what the real one answers was tried by hand (README, Photo check).
 */
@QuarkusTest
@TestProfile(PhotoCheckTest.WithContentSafety.class)
class PhotoCheckTest {

  public static class WithContentSafety implements QuarkusTestProfile {
    @Override
    public Map<String, String> getConfigOverrides() {
      return Map.of("rso.photo-check.endpoint", ContentSafety.start(), "rso.photo-check.key", "test-key");
    }
  }

  /** Answers like the real service, by the photo it gets. */
  static class ContentSafety {
    private static final Pattern CONTENT = Pattern.compile("\"content\":\"([^\"]+)\"");
    private final Map<String, Integer> calls = new ConcurrentHashMap<>();

    static String start() {
      try {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        var contentSafety = new ContentSafety();
        server.createContext("/contentsafety/image:analyze", contentSafety::answer);
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }

    private void answer(HttpExchange exchange) throws IOException {
      try (exchange) {
        Matcher content =
            CONTENT.matcher(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        boolean valid =
            content.find()
                && "test-key".equals(exchange.getRequestHeaders().getFirst("Ocp-Apim-Subscription-Key"))
                && "api-version=2024-09-01".equals(exchange.getRequestURI().getQuery());
        if (!valid) {
          exchange.sendResponseHeaders(400, -1);
          return;
        }
        String photo = new String(Base64.getDecoder().decode(content.group(1)), StandardCharsets.UTF_8);
        int call = calls.merge(photo, 1, Integer::sum);
        switch (photo) {
          case "harmless" -> found(exchange, 0, 0);
          case "violent" -> found(exchange, 0, 4);
          case "busy at first" -> {
            if (call == 1) {
              exchange.sendResponseHeaders(429, -1);
            } else {
              found(exchange, 2, 2);
            }
          }
          // The second try would succeed, but a refusal must not be repeated.
          case "refused" -> {
            if (call == 1) {
              exchange.sendResponseHeaders(400, -1);
            } else {
              found(exchange, 0, 0);
            }
          }
          case "empty answer" -> exchange.sendResponseHeaders(200, -1);
          default -> exchange.sendResponseHeaders(500, -1);
        }
      }
    }

    private static void found(HttpExchange exchange, int sexual, int violence) throws IOException {
      byte[] body =
          ("{\"categoriesAnalysis\":[{\"category\":\"Hate\",\"severity\":0},{\"category\":\"SelfHarm\",\"severity\":0},"
                  + "{\"category\":\"Sexual\",\"severity\":%d},{\"category\":\"Violence\",\"severity\":%d}]}")
              .formatted(sexual, violence)
              .getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().set("Content-Type", "application/json");
      exchange.sendResponseHeaders(200, body.length);
      exchange.getResponseBody().write(body);
    }
  }

  @Inject AgroalDataSource dataSource;

  @ConfigProperty(name = "rso.photos.connection-string")
  String connectionString;

  @BeforeEach
  void cleanUp() throws SQLException {
    ItemRows.deleteAll(dataSource, "avto");
  }

  private static RequestSpecification as(String subject, String role) {
    return given()
        .header(TenantRequestFilter.TENANT_HEADER, "avto")
        .auth()
        .oauth2(TestTokens.user().subject(subject).tenant("avto").roles(role).sign())
        .contentType(ContentType.JSON);
  }

  private static RequestSpecification seller() {
    return as("seller-1", Roles.SELLER);
  }

  /** What the thumbnail function does after an upload. */
  private void makeLargeSize(UUID itemId, UUID photoId, String content) {
    var versions =
        new BlobServiceClientBuilder()
            .connectionString(connectionString)
            .buildClient()
            .getBlobContainerClient("photo-versions");
    versions.createIfNotExists();
    versions
        .getBlobClient("avto/" + itemId + "/" + photoId + "/large")
        .upload(BinaryData.fromString(content), true);
  }

  private static JsonPath submit(UUID itemId, int version) {
    return seller()
        .body(Map.of("version", version))
        .post("/api/v1/items/" + itemId + "/submit")
        .then()
        .statusCode(200)
        .extract()
        .jsonPath();
  }

  private UUID submitted(String photo) throws SQLException {
    UUID photoId = UUID.randomUUID();
    UUID itemId = ItemRows.insert(dataSource, "avto", "seller-1", "Golf", "DRAFT", photoId);
    makeLargeSize(itemId, photoId, photo);
    submit(itemId, 0);
    return itemId;
  }

  private static JsonPath queue() {
    return as("moderator-1", Roles.MODERATOR)
        .get("/api/v1/moderation/items")
        .then()
        .statusCode(200)
        .extract()
        .jsonPath();
  }

  /** The only item in the queue, once its photo has an outcome. */
  private static JsonPath checked() throws InterruptedException {
    long end = System.nanoTime() + Duration.ofSeconds(15).toNanos();
    JsonPath queue = queue();
    while ("IN_PROGRESS".equals(queue.getString("[0].photoCheck.status")) && System.nanoTime() < end) {
      Thread.sleep(100);
      queue = queue();
    }
    return queue;
  }

  private static void assertChecked(String status, String... concerns) throws InterruptedException {
    JsonPath queue = checked();
    assertEquals(status, queue.getString("[0].photoCheck.status"));
    assertEquals(List.of(concerns), queue.getList("[0].photoCheck.concerns"));
  }

  @Test
  void saysThatNothingWasFound() throws Exception {
    submitted("harmless");
    assertChecked("CLEAR");
  }

  @Test
  void pointsOutWhatWasFoundButLeavesTheDecisionToTheModerator() throws Exception {
    UUID itemId = submitted("violent");
    assertChecked("FLAGGED", "VIOLENCE");

    // The version the moderator saw before the outcome came is still good.
    as("moderator-1", Roles.MODERATOR)
        .body(Map.of("version", 1))
        .post("/api/v1/moderation/items/" + itemId + "/approve")
        .then()
        .statusCode(200);
  }

  @Test
  void triesAgainWhenContentSafetyIsBusy() throws Exception {
    submitted("busy at first");
    assertChecked("FLAGGED", "SEXUAL", "VIOLENCE");
  }

  @Test
  void anItemWaitsForReviewAlsoWithoutAnAnswer() throws Exception {
    submitted("broken");
    assertChecked("NOT_CHECKED");
  }

  @Test
  void anAnswerWithoutContentIsNoAnswer() throws Exception {
    submitted("empty answer");
    assertChecked("NOT_CHECKED");
  }

  /** During a rollout an older version, which does not know the outcome, may replace the photo. */
  @Test
  void anOutcomeOfAnotherPhotoDoesNotCount() throws Exception {
    UUID photoId = UUID.randomUUID();
    UUID itemId = ItemRows.insert(dataSource, "avto", "seller-1", "Golf", "DRAFT", photoId);
    try (var connection = dataSource.getConnection();
        var statement =
            connection.prepareStatement(
                "update "
                    + TenantRegistry.schemaFor("avto")
                    + ".items set photo_check = 'CLEAR', checked_photo_id = ? where id = ?")) {
      statement.setObject(1, UUID.randomUUID());
      statement.setObject(2, itemId);
      statement.executeUpdate();
    }
    submit(itemId, 0);
    assertEquals("IN_PROGRESS", queue().getString("[0].photoCheck.status"));
    makeLargeSize(itemId, photoId, "violent");
    assertChecked("FLAGGED", "VIOLENCE");
  }

  @Test
  void submittingAgainRepeatsAFailedCheck() throws Exception {
    UUID photoId = UUID.randomUUID();
    UUID itemId = ItemRows.insert(dataSource, "avto", "seller-1", "Golf", "DRAFT", photoId);
    makeLargeSize(itemId, photoId, "empty answer");
    submit(itemId, 0);
    assertChecked("NOT_CHECKED");

    seller().body(Map.of("version", 1)).post("/api/v1/items/" + itemId + "/withdraw").then().statusCode(200);
    makeLargeSize(itemId, photoId, "harmless");
    submit(itemId, 2);
    assertChecked("CLEAR");
  }

  @Test
  void doesNotRepeatARefusedRequest() throws Exception {
    submitted("refused");
    assertChecked("NOT_CHECKED");
  }

  @Test
  void waitsForThePhotoToBeMade() throws Exception {
    UUID photoId = UUID.randomUUID();
    UUID itemId = ItemRows.insert(dataSource, "avto", "seller-1", "Golf", "DRAFT", photoId);
    submit(itemId, 0);
    assertEquals("IN_PROGRESS", queue().getString("[0].photoCheck.status"));
    makeLargeSize(itemId, photoId, "harmless");
    assertChecked("CLEAR");
  }

  @Test
  void givesUpOnAPhotoThatIsNeverMade() throws Exception {
    submit(ItemRows.insert(dataSource, "avto", "seller-1", "Golf", "DRAFT", UUID.randomUUID()), 0);
    assertChecked("NOT_CHECKED");
  }

  @Test
  void aNewPhotoStartsWithoutTheOldOutcome() throws Exception {
    UUID itemId = submitted("violent");
    assertChecked("FLAGGED", "VIOLENCE");
    seller().body(Map.of("version", 1)).post("/api/v1/items/" + itemId + "/withdraw").then().statusCode(200);
    String photoUrl =
        seller()
            .contentType("image/jpeg")
            .body(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0})
            .put("/api/v1/items/" + itemId + "/photo?version=2")
            .then()
            .statusCode(200)
            .extract()
            .path("photoUrl");
    submit(itemId, 3);
    assertEquals("IN_PROGRESS", queue().getString("[0].photoCheck.status"));
    makeLargeSize(itemId, UUID.fromString(photoUrl.split("/photos/")[1].split("/")[0]), "harmless");
    assertChecked("CLEAR");
  }

  @Test
  void onlyModeratorsSeeTheOutcome() throws Exception {
    UUID itemId = submitted("violent");
    assertChecked("FLAGGED", "VIOLENCE");
    JsonPath own = seller().get("/api/v1/items/" + itemId).then().statusCode(200).extract().jsonPath();
    assertTrue(own.getMap("").containsKey("photoCheck"));
    assertNull(own.get("photoCheck"));
  }
}
