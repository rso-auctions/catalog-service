package si.fri.rso.auctions.catalog.lib.dto;

import java.util.List;
import org.eclipse.microprofile.graphql.Description;
import org.eclipse.microprofile.graphql.NonNull;

/**
 * One page of catalog items.
 *
 * @param page zero-based number of this page
 * @param totalCount items matching the query on all pages
 */
@Description("One page of catalog items.")
public record CatalogItemPage(
    @NonNull List<@NonNull CatalogItem> items,
    @Description("Zero-based number of this page") int page,
    int size,
    @Description("Items matching the query on all pages") int totalCount,
    int totalPages,
    boolean hasNext) {}
