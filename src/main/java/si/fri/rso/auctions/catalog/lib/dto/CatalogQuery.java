package si.fri.rso.auctions.catalog.lib.dto;

import java.util.Set;

/**
 * What the public catalog is asked for.
 *
 * @param categoryCode only items of this category, or all if null
 * @param search only items whose title contains this text (case-insensitive), or all if null or blank
 * @param statuses only items in these statuses; never empty
 * @param page zero-based page number
 * @param size items per page
 */
public record CatalogQuery(
    String categoryCode, String search, Set<PublicItemStatus> statuses, int page, int size) {}
