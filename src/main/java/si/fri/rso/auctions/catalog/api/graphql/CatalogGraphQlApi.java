package si.fri.rso.auctions.catalog.api.graphql;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.eclipse.microprofile.graphql.DefaultValue;
import org.eclipse.microprofile.graphql.Description;
import org.eclipse.microprofile.graphql.GraphQLApi;
import org.eclipse.microprofile.graphql.Id;
import org.eclipse.microprofile.graphql.Name;
import org.eclipse.microprofile.graphql.NonNull;
import org.eclipse.microprofile.graphql.Query;
import si.fri.rso.auctions.catalog.lib.dto.CatalogItem;
import si.fri.rso.auctions.catalog.lib.dto.CatalogItemPage;
import si.fri.rso.auctions.catalog.lib.dto.CatalogQuery;
import si.fri.rso.auctions.catalog.lib.dto.Category;
import si.fri.rso.auctions.catalog.lib.dto.PublicItemStatus;
import si.fri.rso.auctions.catalog.service.CatalogService;
import si.fri.rso.auctions.catalog.service.CategoryService;

/**
 * The public catalog over GraphQL, for browsing: everyone may read it, with or without a token. Writing stays on the
 * REST API. Runs in the tenant of the request ({@link GraphQlTenant}).
 */
@GraphQLApi
@GraphQlTenant
public class CatalogGraphQlApi {

  /** Highest page number; with at most 100 items per page, offsets stay far from int overflow. */
  static final int MAX_PAGE = 10_000;

  static final int DEFAULT_SIZE = 20;

  private final CatalogService catalogService;
  private final CategoryService categoryService;

  public CatalogGraphQlApi(CatalogService catalogService, CategoryService categoryService) {
    this.catalogService = catalogService;
    this.categoryService = categoryService;
  }

  @Query("items")
  @Description("Public items of the auction house, most recently approved first.")
  public @NonNull CatalogItemPage items(
      @Name("categoryCode") @Description("Only items of this category") @Size(max = 64) String categoryCode,
      @Name("search") @Description("Only items whose title contains this text, case-insensitive") @Size(max = 100)
          String search,
      @Name("statuses")
          @DefaultValue("[\"APPROVED\", \"IN_AUCTION\"]")
          @Description("Only items in these statuses; an empty list means the default")
          List<@NonNull PublicItemStatus> statuses,
      @Name("page") @DefaultValue("0") @Description("Zero-based page number, up to 10000") @Min(0) @Max(MAX_PAGE)
          Integer page,
      @Name("size") @DefaultValue("20") @Description("Items per page, 1 to 100") @Min(1) @Max(100) Integer size) {
    Set<PublicItemStatus> wanted =
        statuses == null || statuses.isEmpty()
            ? EnumSet.of(PublicItemStatus.APPROVED, PublicItemStatus.IN_AUCTION)
            : EnumSet.copyOf(statuses);
    // An explicit null means the default, as for statuses (a primitive int would fail on it).
    return catalogService.browse(
        new CatalogQuery(
            categoryCode, search, wanted, page == null ? 0 : page, size == null ? DEFAULT_SIZE : size));
  }

  @Query("item")
  @Description("A public item, or null if there is none with this id or it is not public.")
  public CatalogItem item(@Name("id") @Id @NonNull String id) {
    UUID itemId;
    try {
      itemId = UUID.fromString(id);
    } catch (IllegalArgumentException e) {
      return null; // No item has an id that is no UUID.
    }
    return catalogService.findPublic(itemId).orElse(null);
  }

  @Query("categories")
  @Description("All categories of the auction house, by name.")
  public @NonNull List<@NonNull Category> categories() {
    return categoryService.getAll();
  }
}
