package si.fri.rso.auctions.catalog.api.graphql;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;

import io.agroal.api.AgroalDataSource;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.response.ValidatableResponse;
import io.restassured.specification.RequestSpecification;
import jakarta.inject.Inject;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import si.fri.rso.auctions.catalog.security.Roles;
import si.fri.rso.auctions.catalog.support.ItemRows;
import si.fri.rso.auctions.catalog.support.TestTokens;
import si.fri.rso.auctions.catalog.tenancy.TenantRequestFilter;

@QuarkusTest
class CatalogGraphQlApiTest {

  private static final String ITEMS = "{ items { items { title status category { code } } totalCount } }";

  @Inject AgroalDataSource dataSource;

  @BeforeEach
  void cleanUp() throws SQLException {
    ItemRows.deleteAll(dataSource, "avto", "tech");
  }

  private static ValidatableResponse query(RequestSpecification request, String query) {
    return request
        .contentType(ContentType.JSON)
        .body(Map.of("query", query))
        .post("/graphql")
        .then()
        .statusCode(200);
  }

  private static ValidatableResponse query(String tenant, String query) {
    return query(given().header(TenantRequestFilter.TENANT_HEADER, tenant), query);
  }

  private UUID item(String title, String status, UUID category, Instant reviewedAt) throws SQLException {
    UUID id = ItemRows.insert(dataSource, "avto", "seller-1", title, status, null);
    ItemRows.categorizeAndReview(dataSource, "avto", id, category, reviewedAt);
    return id;
  }

  @Test
  void listsApprovedAndAuctionedItemsNewestFirst() throws SQLException {
    item("Older", "APPROVED", ItemRows.VEHICLES, Instant.parse("2026-12-01T10:00:00Z"));
    item("Newer", "IN_AUCTION", ItemRows.VEHICLES, Instant.parse("2026-12-10T10:00:00Z"));
    item("Sold", "SOLD", ItemRows.VEHICLES, Instant.parse("2026-12-11T10:00:00Z"));
    ItemRows.insert(dataSource, "avto", "seller-1", "Draft", "DRAFT", null);
    ItemRows.insert(dataSource, "avto", "seller-1", "Pending", "PENDING_REVIEW", null);
    ItemRows.insert(dataSource, "avto", "seller-1", "Rejected", "REJECTED", null);
    query("avto", ITEMS)
        .body("errors", nullValue())
        .body("data.items.items.title", contains("Newer", "Older"))
        .body("data.items.items.status", contains("IN_AUCTION", "APPROVED"))
        .body("data.items.totalCount", is(2));
  }

  @Test
  void listsSoldItemsWhenAsked() throws SQLException {
    item("Approved", "APPROVED", ItemRows.VEHICLES, Instant.parse("2026-12-01T10:00:00Z"));
    item("Sold", "SOLD", ItemRows.VEHICLES, Instant.parse("2026-12-02T10:00:00Z"));
    query("avto", "{ items(statuses: [SOLD]) { items { title } } }")
        .body("data.items.items.title", contains("Sold"));
  }

  @Test
  void filtersByCategoryAndTitle() throws SQLException {
    Instant at = Instant.parse("2026-12-01T10:00:00Z");
    item("Volkswagen Golf", "APPROVED", ItemRows.VEHICLES, at);
    item("Golf clubs 100%", "APPROVED", ItemRows.ELECTRONICS, at.plusSeconds(1));
    item("Laptop", "APPROVED", ItemRows.ELECTRONICS, at.plusSeconds(2));
    query("avto", "{ items(categoryCode: \"ELECTRONICS\") { items { title } } }")
        .body("data.items.items.title", contains("Laptop", "Golf clubs 100%"));
    query("avto", "{ items(search: \"  gOLF \") { items { title } } }")
        .body("data.items.items.title", contains("Golf clubs 100%", "Volkswagen Golf"));
    query("avto", "{ items(search: \"golf\", categoryCode: \"VEHICLES\") { items { title } } }")
        .body("data.items.items.title", contains("Volkswagen Golf"));
    // % and _ match themselves, not any text.
    query("avto", "{ items(search: \"100%\") { items { title } } }")
        .body("data.items.items.title", contains("Golf clubs 100%"));
    query("avto", "{ items(search: \"%\") { totalCount } }").body("data.items.totalCount", is(1));
    query("avto", "{ items(search: \"_\") { totalCount } }").body("data.items.totalCount", is(0));
    query("avto", "{ items(search: \"\\\\\") { totalCount } }")
        .body("errors", nullValue())
        .body("data.items.totalCount", is(0));
  }

  @Test
  void pagesThroughResults() throws SQLException {
    Instant at = Instant.parse("2026-12-01T10:00:00Z");
    for (int i = 1; i <= 5; i++) {
      item("Item " + i, "APPROVED", ItemRows.VEHICLES, at.plusSeconds(i));
    }
    query("avto", "{ items(page: 1, size: 2) { items { title } page size totalCount totalPages hasNext } }")
        .body("data.items.items.title", contains("Item 3", "Item 2"))
        .body("data.items.page", is(1))
        .body("data.items.size", is(2))
        .body("data.items.totalCount", is(5))
        .body("data.items.totalPages", is(3))
        .body("data.items.hasNext", is(true));
    query("avto", "{ items(page: 2, size: 2) { items { title } hasNext } }")
        .body("data.items.items.title", contains("Item 1"))
        .body("data.items.hasNext", is(false));
  }

  @Test
  void rejectsPagingOutOfRange() {
    String[] invalid = {"size: 101", "size: 0", "page: -1", "page: 10001"};
    for (String arguments : invalid) {
      query("avto", "{ items(" + arguments + ") { totalCount } }")
          .body("data", nullValue())
          .body("errors[0].extensions.classification", is("ValidationError"));
    }
  }

  @Test
  void nullPagingMeansTheDefault() {
    query("avto", "{ items(page: null, size: null) { page size } }")
        .body("errors", nullValue())
        .body("data.items.page", is(0))
        .body("data.items.size", is(20));
  }

  @Test
  void returnsEmptyPageBeyondTheEnd() throws SQLException {
    item("Golf", "APPROVED", ItemRows.VEHICLES, Instant.parse("2026-12-01T10:00:00Z"));
    query("avto", "{ items(page: 10000, size: 100) { items { title } totalCount totalPages hasNext } }")
        .body("errors", nullValue())
        .body("data.items.items", empty())
        .body("data.items.totalCount", is(1))
        .body("data.items.totalPages", is(1))
        .body("data.items.hasNext", is(false));
  }

  @Test
  void emptyCatalogHasNoPages() {
    query("avto", "{ items { totalCount totalPages hasNext } }")
        .body("data.items.totalCount", is(0))
        .body("data.items.totalPages", is(0))
        .body("data.items.hasNext", is(false));
  }

  @Test
  void emptyStatusListMeansTheDefault() throws SQLException {
    item("Approved", "APPROVED", ItemRows.VEHICLES, Instant.parse("2026-12-01T10:00:00Z"));
    item("Sold", "SOLD", ItemRows.VEHICLES, Instant.parse("2026-12-02T10:00:00Z"));
    query("avto", "{ items(statuses: []) { items { title } } }").body("data.items.items.title", contains("Approved"));
  }

  @Test
  void limitsTheCostOfARequest() {
    StringBuilder aliases = new StringBuilder("{");
    for (int i = 0; i < 40; i++) {
      aliases.append(" a").append(i).append(": items(size: 100) { totalCount }");
    }
    query("avto", aliases.append(" }").toString())
        .body("data", nullValue())
        .body("errors[0].message", containsString("complexity"));
  }

  @Test
  void errorsNameNoExceptionClasses() {
    query(given(), ITEMS)
        .body("errors[0].extensions.keySet()", containsInAnyOrder("classification", "code"))
        .body("errors[0].message", not(containsString("Exception")));
    query("avto", "{ items(page: -1) { totalCount } }")
        .body("errors[0].extensions.classification", is("ValidationError"));
  }

  @Test
  void returnsOnlyPublicItemById() throws SQLException {
    UUID approved = item("Golf", "APPROVED", ItemRows.VEHICLES, Instant.parse("2026-12-01T10:00:00Z"));
    UUID draft = ItemRows.insert(dataSource, "avto", "seller-1", "Draft", "DRAFT", null);
    query("avto", "{ item(id: \"" + approved + "\") { id title description category { code name } approvedAt } }")
        .body("data.item.id", is(approved.toString()))
        .body("data.item.category.code", is("VEHICLES"))
        .body("data.item.approvedAt", notNullValue());
    query("avto", "{ item(id: \"" + draft + "\") { title } }")
        .body("errors", nullValue())
        .body("data.item", nullValue());
    query("tech", "{ item(id: \"" + approved + "\") { title } }").body("data.item", nullValue());
    query("avto", "{ item(id: \"not-a-uuid\") { title } }")
        .body("errors", nullValue())
        .body("data.item", nullValue());
  }

  @Test
  void doesNotExposeSellerFields() {
    query("avto", "{ items { items { sellerId } } }")
        .body("errors[0].extensions.classification", is("ValidationError"));
  }

  @Test
  void listsCategories() {
    query("avto", "{ categories { code } }").body("data.categories.code", hasItems("VEHICLES", "ELECTRONICS"));
  }

  @Test
  void staysInTheTenantOfTheRequest() throws SQLException {
    item("Golf", "APPROVED", ItemRows.VEHICLES, Instant.parse("2026-12-01T10:00:00Z"));
    query("tech", ITEMS).body("data.items.items", empty());
  }

  @Test
  void needsAKnownTenant() {
    query(given(), ITEMS).body("data", nullValue()).body("errors[0].extensions.code", is("TENANT_MISSING"));
    query("unknown", ITEMS).body("errors[0].extensions.code", is("TENANT_UNKNOWN"));
  }

  @Test
  void checksTheTenantOfSignedInUsers() {
    String techUser = TestTokens.user().tenant("tech").roles(Roles.BIDDER).sign();
    query(given().header(TenantRequestFilter.TENANT_HEADER, "avto").auth().oauth2(techUser), ITEMS)
        .body("data", nullValue())
        .body("errors[0].extensions.code", is("TENANT_MISMATCH"));
    query(given().header(TenantRequestFilter.TENANT_HEADER, "tech").auth().oauth2(techUser), ITEMS)
        .body("errors", nullValue());
  }

  @Test
  void rejectsInvalidToken() {
    given()
        .header(TenantRequestFilter.TENANT_HEADER, "avto")
        .auth()
        .oauth2("not-a-jwt")
        .contentType(ContentType.JSON)
        .body(Map.of("query", ITEMS))
        .post("/graphql")
        .then()
        .statusCode(401);
  }
}
