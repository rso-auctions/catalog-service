package si.fri.rso.auctions.catalog.api;

import static io.restassured.RestAssured.given;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;

import io.agroal.api.AgroalDataSource;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.specification.RequestSpecification;
import jakarta.inject.Inject;
import java.sql.SQLException;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import si.fri.rso.auctions.catalog.security.Roles;
import si.fri.rso.auctions.catalog.support.ItemRows;
import si.fri.rso.auctions.catalog.support.TestTokens;
import si.fri.rso.auctions.catalog.tenancy.TenantRequestFilter;

@QuarkusTest
class ItemResourceTest {

  private static final String ITEMS = "/api/v1/items";
  private static final String SELLER = "seller-1";
  private static final String OTHER_SELLER = "seller-2";
  private static final String ELECTRONICS = "2ad595c4-ae08-4973-be76-cf80f016e986";

  @Inject AgroalDataSource dataSource;

  @BeforeEach
  void cleanUp() throws SQLException {
    ItemRows.deleteAll(dataSource, "avto", "tech");
  }

  private static RequestSpecification as(String subject, String tenant, String... roles) {
    return given()
        .header(TenantRequestFilter.TENANT_HEADER, tenant)
        .auth()
        .oauth2(TestTokens.user().subject(subject).tenant(tenant).roles(roles).sign())
        .contentType(ContentType.JSON);
  }

  private static RequestSpecification seller() {
    return as(SELLER, "avto", Roles.SELLER);
  }

  private static RequestSpecification anonymous() {
    return given().header(TenantRequestFilter.TENANT_HEADER, "avto");
  }

  private static Map<String, Object> body(String title, Object categoryId) {
    return Map.of("title", title, "description", "Opis", "categoryId", categoryId);
  }

  private static String createDraft(String title) {
    return seller().body(body(title, ItemRows.VEHICLES)).post(ITEMS).then().statusCode(201).extract().path("id");
  }

  @Test
  void sellerCreatesDraft() {
    seller()
        .body(body("Golf 2016", ItemRows.VEHICLES))
        .post(ITEMS)
        .then()
        .statusCode(201)
        .body("status", is("DRAFT"))
        .body("sellerId", is(SELLER))
        .body("title", is("Golf 2016"))
        .body("categoryCode", is("VEHICLES"))
        .body("thumbnailUrl", nullValue())
        .body("version", is(0));
  }

  @Test
  void locationPointsAtTheNewItem() {
    var response = seller().body(body("Golf 2016", ItemRows.VEHICLES)).post(ITEMS).then().statusCode(201).extract();
    String id = response.path("id");
    String location = response.header("Location");
    assertThat(location, endsWith("/catalog/api/v1/items/" + id));
  }

  @Test
  void createNeedsSellerRole() {
    as(SELLER, "avto", Roles.BIDDER).body(body("Golf", ItemRows.VEHICLES)).post(ITEMS).then().statusCode(403);
    anonymous()
        .contentType(ContentType.JSON)
        .body(body("Golf", ItemRows.VEHICLES))
        .post(ITEMS)
        .then()
        .statusCode(401);
  }

  @Test
  void createValidatesFields() {
    seller()
        .body(Map.of("title", " ", "categoryId", ItemRows.VEHICLES))
        .post(ITEMS)
        .then()
        .statusCode(400)
        .body("code", is("VALIDATION_FAILED"))
        .body("message", is("title: must not be blank"));
    seller()
        .body(Map.of("title", "x".repeat(201), "description", "y".repeat(4001)))
        .post(ITEMS)
        .then()
        .statusCode(400)
        .body(
            "message",
            is(
                "categoryId: must not be null; description: size must be between 0 and 4000;"
                    + " title: size must be between 0 and 200"));
  }

  @Test
  void createRejectsUnknownCategory() {
    seller()
        .body(body("Golf", UUID.randomUUID()))
        .post(ITEMS)
        .then()
        .statusCode(400)
        .body("code", is("UNKNOWN_CATEGORY"));
  }

  @Test
  void draftIsSeenOnlyBySellerAndModerators() {
    String id = createDraft("Golf");
    seller().get(ITEMS + "/" + id).then().statusCode(200).body("title", is("Golf"));
    as("moderator-1", "avto", Roles.MODERATOR).get(ITEMS + "/" + id).then().statusCode(200);
    as(OTHER_SELLER, "avto", Roles.SELLER)
        .get(ITEMS + "/" + id)
        .then()
        .statusCode(404)
        .body("code", is("ITEM_NOT_FOUND"));
    anonymous().get(ITEMS + "/" + id).then().statusCode(404);
  }

  @Test
  void approvedItemIsPublic() throws SQLException {
    UUID id = ItemRows.insert(dataSource, "avto", SELLER, "Approved Golf", "APPROVED", null);
    anonymous().get(ITEMS + "/" + id).then().statusCode(200).body("status", is("APPROVED"));
  }

  @Test
  void itemsStayInTheirTenant() {
    String id = createDraft("Golf");
    as(SELLER, "tech", Roles.SELLER).get(ITEMS + "/" + id).then().statusCode(404);
    as(SELLER, "tech", Roles.SELLER).get("/api/v1/me/items").then().statusCode(200).body("$", empty());
  }

  @Test
  void listsOnlyOwnItemsNewestFirst() throws SQLException {
    createDraft("First");
    createDraft("Second");
    ItemRows.insert(dataSource, "avto", OTHER_SELLER, "Not mine", "APPROVED", null);
    seller().get("/api/v1/me/items").then().statusCode(200).body("title", contains("Second", "First"));
  }

  @Test
  void sellerUpdatesDraftWithCurrentVersion() {
    String id = createDraft("Golf");
    seller()
        .body(Map.of("title", "Golf GTI", "categoryId", ELECTRONICS, "version", 0))
        .put(ITEMS + "/" + id)
        .then()
        .statusCode(200)
        .body("title", is("Golf GTI"))
        .body("description", nullValue())
        .body("categoryCode", is("ELECTRONICS"))
        .body("version", is(1));
  }

  @Test
  void updateWithOldVersionConflicts() {
    String id = createDraft("Golf");
    seller()
        .body(Map.of("title", "A", "categoryId", ItemRows.VEHICLES, "version", 0))
        .put(ITEMS + "/" + id)
        .then()
        .statusCode(200);
    seller()
        .body(Map.of("title", "B", "categoryId", ItemRows.VEHICLES, "version", 0))
        .put(ITEMS + "/" + id)
        .then()
        .statusCode(409)
        .body("code", is("VERSION_CONFLICT"));
  }

  @Test
  void updateNeedsVersion() {
    String id = createDraft("Golf");
    seller()
        .body(Map.of("title", "A", "categoryId", ItemRows.VEHICLES))
        .put(ITEMS + "/" + id)
        .then()
        .statusCode(400)
        .body("message", is("version: must not be null"));
  }

  @Test
  void otherSellerCannotChangeItems() throws SQLException {
    String draft = createDraft("Golf");
    UUID approved = ItemRows.insert(dataSource, "avto", SELLER, "Approved", "APPROVED", null);
    Map<String, Object> change = Map.of("title", "Mine now", "categoryId", ItemRows.VEHICLES, "version", 0);
    as(OTHER_SELLER, "avto", Roles.SELLER).body(change).put(ITEMS + "/" + draft).then().statusCode(404);
    as(OTHER_SELLER, "avto", Roles.SELLER)
        .body(change)
        .put(ITEMS + "/" + approved)
        .then()
        .statusCode(403)
        .body("code", is("NOT_ITEM_OWNER"));
    as(OTHER_SELLER, "avto", Roles.SELLER).delete(ITEMS + "/" + draft).then().statusCode(404);
  }

  @Test
  void approvedItemIsNoLongerEditableButDeletable() throws SQLException {
    UUID id = ItemRows.insert(dataSource, "avto", SELLER, "Approved", "APPROVED", null);
    seller()
        .body(Map.of("title", "Changed", "categoryId", ItemRows.VEHICLES, "version", 0))
        .put(ITEMS + "/" + id)
        .then()
        .statusCode(409)
        .body("code", is("ITEM_NOT_EDITABLE"));
    seller().delete(ITEMS + "/" + id).then().statusCode(204);
  }

  @Test
  void itemsUnderReviewOrInAuctionCannotBeDeleted() throws SQLException {
    UUID pending = ItemRows.insert(dataSource, "avto", SELLER, "Pending", "PENDING_REVIEW", null);
    UUID inAuction = ItemRows.insert(dataSource, "avto", SELLER, "In auction", "IN_AUCTION", null);
    seller().delete(ITEMS + "/" + pending).then().statusCode(409).body("code", is("ITEM_NOT_EDITABLE"));
    seller().delete(ITEMS + "/" + inAuction).then().statusCode(409).body("code", is("ITEM_NOT_EDITABLE"));
  }

  @Test
  void correctedRejectedItemBecomesDraft() throws SQLException {
    UUID id = ItemRows.insert(dataSource, "avto", SELLER, "Rejected", "REJECTED", null);
    seller()
        .body(Map.of("title", "Corrected", "categoryId", ItemRows.VEHICLES, "version", 0))
        .put(ITEMS + "/" + id)
        .then()
        .statusCode(200)
        .body("status", is("DRAFT"));
  }

  @Test
  void sellerDeletesDraft() {
    String id = createDraft("Golf");
    seller().delete(ITEMS + "/" + id).then().statusCode(204);
    seller().get(ITEMS + "/" + id).then().statusCode(404);
  }

  @Test
  void myItemsNeedSellerRole() {
    anonymous().get("/api/v1/me/items").then().statusCode(401);
    as("bidder-1", "avto", Roles.BIDDER).get("/api/v1/me/items").then().statusCode(403);
  }

  @Test
  void itemUnderReviewIsSeenButNotEditableBySeller() throws SQLException {
    UUID id = ItemRows.insert(dataSource, "avto", SELLER, "Pending", "PENDING_REVIEW", null);
    seller().get(ITEMS + "/" + id).then().statusCode(200).body("status", is("PENDING_REVIEW"));
    seller()
        .body(Map.of("title", "Changed", "categoryId", ItemRows.VEHICLES, "version", 0))
        .put(ITEMS + "/" + id)
        .then()
        .statusCode(409)
        .body("code", is("ITEM_NOT_EDITABLE"));
  }

  @Test
  void moderatorWithoutSellerRoleCannotEdit() {
    String id = createDraft("Golf");
    as("moderator-1", "avto", Roles.MODERATOR)
        .body(Map.of("title", "Changed", "categoryId", ItemRows.VEHICLES, "version", 0))
        .put(ITEMS + "/" + id)
        .then()
        .statusCode(403);
  }

  @Test
  void sellerDeletesRejectedItem() throws SQLException {
    UUID id = ItemRows.insert(dataSource, "avto", SELLER, "Rejected", "REJECTED", null);
    seller().delete(ITEMS + "/" + id).then().statusCode(204);
  }

  @Test
  void malformedBodiesGetErrorCodes() {
    seller().body("{\"title\": ").post(ITEMS).then().statusCode(400).body("code", is("MALFORMED_REQUEST"));
    seller()
        .body(Map.of("title", "Golf", "categoryId", "not-a-uuid"))
        .post(ITEMS)
        .then()
        .statusCode(400)
        .body("code", is("MALFORMED_REQUEST"))
        .body("message", not(containsString("not-a-uuid")));
    seller()
        .body(Map.of("title", "Golf", "categoryId", ItemRows.VEHICLES, "version", "abc"))
        .put(ITEMS + "/" + UUID.randomUUID())
        .then()
        .statusCode(400)
        .body("code", is("MALFORMED_REQUEST"));
    seller()
        .contentType(ContentType.TEXT)
        .body("Golf")
        .post(ITEMS)
        .then()
        .statusCode(415)
        .body("code", is("UNSUPPORTED_MEDIA_TYPE"));
    anonymous().get(ITEMS + "/not-a-uuid").then().statusCode(404).body("code", is("NOT_FOUND"));
  }

  @Test
  void openApiDocumentsTheTokenOnSellerOperations() {
    given()
        .get("/q/openapi?format=json")
        .then()
        .statusCode(200)
        .body("paths.'/catalog/api/v1/items'.post.security[0]", hasKey("bearer"))
        .body("paths.'/catalog/api/v1/items/{id}'.put.security[0]", hasKey("bearer"))
        .body("paths.'/catalog/api/v1/items/{id}'.delete.security[0]", hasKey("bearer"))
        .body("paths.'/catalog/api/v1/me/items'.get.security[0]", hasKey("bearer"))
        .body("paths.'/catalog/api/v1/items/{id}'.get.security", nullValue());
  }
}
