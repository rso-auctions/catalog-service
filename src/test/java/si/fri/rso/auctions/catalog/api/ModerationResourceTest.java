package si.fri.rso.auctions.catalog.api;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;

import io.agroal.api.AgroalDataSource;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.specification.RequestSpecification;
import jakarta.inject.Inject;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import si.fri.rso.auctions.catalog.security.Roles;
import si.fri.rso.auctions.catalog.support.ItemRows;
import si.fri.rso.auctions.catalog.support.TestTokens;
import si.fri.rso.auctions.catalog.tenancy.TenantRegistry;
import si.fri.rso.auctions.catalog.tenancy.TenantRequestFilter;

@QuarkusTest
class ModerationResourceTest {

  private static final String ITEMS = "/api/v1/items";
  private static final String QUEUE = "/api/v1/moderation/items";
  private static final String SELLER = "seller-1";
  private static final String MODERATOR = "moderator-1";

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

  private static RequestSpecification moderator() {
    return as(MODERATOR, "avto", Roles.MODERATOR);
  }

  private static String createDraft(String title) {
    return seller()
        .body(Map.of("title", title, "categoryId", ItemRows.VEHICLES))
        .post(ITEMS)
        .then()
        .statusCode(201)
        .extract()
        .path("id");
  }

  /** Creates and submits an item; it then has version 1. */
  private static String submitted(String title) {
    String id = createDraft(title);
    seller().body(Map.of("version", 0)).post(ITEMS + "/" + id + "/submit").then().statusCode(200);
    return id;
  }

  @Test
  void sellerSubmitsDraft() {
    String id = createDraft("Golf");
    seller()
        .body(Map.of("version", 0))
        .post(ITEMS + "/" + id + "/submit")
        .then()
        .statusCode(200)
        .body("status", is("PENDING_REVIEW"))
        .body("submittedAt", notNullValue())
        .body("version", is(1));
  }

  @Test
  void secondSubmitSaysItIsAlreadySubmitted() {
    String id = submitted("Golf");
    // A double click sends the version the seller saw before the first click.
    seller()
        .body(Map.of("version", 0))
        .post(ITEMS + "/" + id + "/submit")
        .then()
        .statusCode(409)
        .body("code", is("INVALID_STATUS_TRANSITION"));
  }

  @Test
  void submitChecksOwnerAndVersion() {
    String id = createDraft("Golf");
    as("seller-2", "avto", Roles.SELLER)
        .body(Map.of("version", 0))
        .post(ITEMS + "/" + id + "/submit")
        .then()
        .statusCode(404);
    seller()
        .body(Map.of("version", 7))
        .post(ITEMS + "/" + id + "/submit")
        .then()
        .statusCode(409)
        .body("code", is("VERSION_CONFLICT"));
  }

  @Test
  void queueListsSubmittedItemsLongestWaitingFirst() throws SQLException {
    submitted("First");
    submitted("Second");
    createDraft("Draft");
    ItemRows.insert(dataSource, "avto", SELLER, "Approved", "APPROVED", null);
    moderator().get(QUEUE).then().statusCode(200).body("title", contains("First", "Second"));
  }

  @Test
  void rejectedItemMustBeEditedBeforeResubmission() throws SQLException {
    UUID id = ItemRows.insert(dataSource, "avto", SELLER, "Rejected", "REJECTED", null);
    seller()
        .body(Map.of("version", 0))
        .post(ITEMS + "/" + id + "/submit")
        .then()
        .statusCode(409)
        .body("code", is("INVALID_STATUS_TRANSITION"));
  }

  @Test
  void sellerWithdrawsItemFromReview() {
    String id = submitted("Golf");
    seller()
        .body(Map.of("version", 1))
        .post(ITEMS + "/" + id + "/withdraw")
        .then()
        .statusCode(200)
        .body("status", is("DRAFT"))
        .body("version", is(2));
    moderator().get(QUEUE).then().body("$", empty());
    seller()
        .body(Map.of("version", 2))
        .post(ITEMS + "/" + id + "/withdraw")
        .then()
        .statusCode(409)
        .body("code", is("INVALID_STATUS_TRANSITION"));
  }

  @Test
  void queueLeavesOutTheModeratorsOwnItems() {
    as(MODERATOR, "avto", Roles.SELLER, Roles.MODERATOR)
        .body(Map.of("title", "Mine", "categoryId", ItemRows.VEHICLES))
        .post(ITEMS)
        .then()
        .statusCode(201);
    String own =
        as(MODERATOR, "avto", Roles.SELLER, Roles.MODERATOR).get("/api/v1/me/items").then().extract().path("[0].id");
    as(MODERATOR, "avto", Roles.SELLER, Roles.MODERATOR)
        .body(Map.of("version", 0))
        .post(ITEMS + "/" + own + "/submit")
        .then()
        .statusCode(200);
    submitted("Someone else's");
    moderator().get(QUEUE).then().body("title", contains("Someone else's"));
    as("moderator-2", "avto", Roles.MODERATOR).get(QUEUE).then().body("title", contains("Mine", "Someone else's"));
  }

  @Test
  void queueStaysInItsTenant() {
    submitted("Golf");
    as(MODERATOR, "tech", Roles.MODERATOR).get(QUEUE).then().statusCode(200).body("$", empty());
  }

  @Test
  void moderationNeedsModeratorRole() {
    String id = submitted("Golf");
    seller().get(QUEUE).then().statusCode(403);
    as("seller-2", "avto", Roles.SELLER)
        .body(Map.of("version", 1))
        .post(QUEUE + "/" + id + "/approve")
        .then()
        .statusCode(403);
    given().header(TenantRequestFilter.TENANT_HEADER, "avto").get(QUEUE).then().statusCode(401);
  }

  @Test
  void moderatorApprovesSubmittedItem() {
    String id = submitted("Golf");
    moderator()
        .body(Map.of("version", 1))
        .post(QUEUE + "/" + id + "/approve")
        .then()
        .statusCode(200)
        .body("status", is("APPROVED"))
        .body("version", is(2));
    given().header(TenantRequestFilter.TENANT_HEADER, "avto").get(ITEMS + "/" + id).then().statusCode(200);
    moderator().get(QUEUE).then().body("$", empty());
  }

  @Test
  void rejectionReasonReachesSellerAndClearsOnResubmission() {
    String id = submitted("Golf");
    moderator()
        .body(Map.of("version", 1, "reason", "  Manjka fotografija.  "))
        .post(QUEUE + "/" + id + "/reject")
        .then()
        .statusCode(200)
        .body("status", is("REJECTED"))
        .body("rejectionReason", is("Manjka fotografija."));
    seller()
        .body(Map.of("title", "Golf s fotografijo", "categoryId", ItemRows.VEHICLES, "version", 2))
        .put(ITEMS + "/" + id)
        .then()
        .statusCode(200)
        .body("status", is("DRAFT"))
        .body("rejectionReason", is("Manjka fotografija."));
    seller()
        .body(Map.of("version", 3))
        .post(ITEMS + "/" + id + "/submit")
        .then()
        .statusCode(200)
        .body("status", is("PENDING_REVIEW"))
        .body("rejectionReason", nullValue());
  }

  @Test
  void rejectionNeedsReason() {
    String id = submitted("Golf");
    for (String blank : new String[] {" ", "\u2003\u00a0"}) {
      moderator()
          .body(Map.of("version", 1, "reason", blank))
          .post(QUEUE + "/" + id + "/reject")
          .then()
          .statusCode(400)
          .body("code", is("VALIDATION_FAILED"))
          .body("message", is("reason: must not be blank"));
    }
    moderator()
        .body(Map.of("version", 1, "reason", "x".repeat(1001)))
        .post(QUEUE + "/" + id + "/reject")
        .then()
        .statusCode(400)
        .body("message", is("reason: size must be between 0 and 1000"));
  }

  @Test
  void reviewRecordsModeratorAndTime() throws SQLException {
    String id = submitted("Golf");
    moderator().body(Map.of("version", 1)).post(QUEUE + "/" + id + "/approve").then().statusCode(200);
    try (Connection connection = dataSource.getConnection();
        PreparedStatement statement =
            connection.prepareStatement(
                "select reviewed_by, reviewed_at from " + TenantRegistry.schemaFor("avto") + ".items where id = ?")) {
      statement.setObject(1, UUID.fromString(id));
      try (ResultSet row = statement.executeQuery()) {
        assertTrue(row.next());
        assertEquals(MODERATOR, row.getString("reviewed_by"));
        assertNotNull(row.getTimestamp("reviewed_at"));
      }
    }
  }

  @Test
  void onlySubmittedItemsCanBeReviewed() throws SQLException {
    String draft = createDraft("Draft");
    UUID approved = ItemRows.insert(dataSource, "avto", SELLER, "Approved", "APPROVED", null);
    moderator()
        .body(Map.of("version", 0))
        .post(QUEUE + "/" + draft + "/approve")
        .then()
        .statusCode(409)
        .body("code", is("INVALID_STATUS_TRANSITION"));
    moderator()
        .body(Map.of("version", 0, "reason", "Ne"))
        .post(QUEUE + "/" + approved + "/reject")
        .then()
        .statusCode(409)
        .body("code", is("INVALID_STATUS_TRANSITION"));
  }

  @Test
  void reviewChecksVersion() {
    String id = submitted("Golf");
    moderator()
        .body(Map.of("version", 0))
        .post(QUEUE + "/" + id + "/approve")
        .then()
        .statusCode(409)
        .body("code", is("VERSION_CONFLICT"));
    moderator()
        .body(Map.of("version", 0, "reason", "Ne"))
        .post(QUEUE + "/" + id + "/reject")
        .then()
        .statusCode(409)
        .body("code", is("VERSION_CONFLICT"));
  }

  @Test
  void secondReviewSaysItIsAlreadyReviewed() {
    String id = submitted("Golf");
    moderator().body(Map.of("version", 1)).post(QUEUE + "/" + id + "/approve").then().statusCode(200);
    as("moderator-2", "avto", Roles.MODERATOR)
        .body(Map.of("version", 1, "reason", "Ne"))
        .post(QUEUE + "/" + id + "/reject")
        .then()
        .statusCode(409)
        .body("code", is("INVALID_STATUS_TRANSITION"));
  }

  @Test
  void moderatorCannotReviewOwnItem() {
    String id =
        as(MODERATOR, "avto", Roles.SELLER, Roles.MODERATOR)
            .body(Map.of("title", "Mine", "categoryId", ItemRows.VEHICLES))
            .post(ITEMS)
            .then()
            .statusCode(201)
            .extract()
            .path("id");
    as(MODERATOR, "avto", Roles.SELLER, Roles.MODERATOR)
        .body(Map.of("version", 0))
        .post(ITEMS + "/" + id + "/submit")
        .then()
        .statusCode(200);
    moderator()
        .body(Map.of("version", 1))
        .post(QUEUE + "/" + id + "/approve")
        .then()
        .statusCode(403)
        .body("code", is("OWN_ITEM"));
    moderator()
        .body(Map.of("version", 1, "reason", "Ne"))
        .post(QUEUE + "/" + id + "/reject")
        .then()
        .statusCode(403)
        .body("code", is("OWN_ITEM"));
  }

  @Test
  void unknownItemIsNotFound() {
    moderator()
        .body(Map.of("version", 0))
        .post(QUEUE + "/" + UUID.randomUUID() + "/approve")
        .then()
        .statusCode(404)
        .body("code", is("ITEM_NOT_FOUND"));
  }

  @Test
  void openApiDocumentsTheTokenOnModeration() {
    given()
        .get("/q/openapi?format=json")
        .then()
        .body("paths.'/catalog/api/v1/moderation/items'.get.security[0]", hasKey("bearer"))
        .body("paths.'/catalog/api/v1/moderation/items/{id}/reject'.post.security[0]", hasKey("bearer"))
        .body("paths.'/catalog/api/v1/items/{id}/submit'.post.security[0]", hasKey("bearer"));
  }
}
