package si.fri.rso.auctions.catalog.service;

import java.util.Optional;
import java.util.UUID;
import si.fri.rso.auctions.catalog.lib.dto.CatalogItem;
import si.fri.rso.auctions.catalog.lib.dto.CatalogItemPage;
import si.fri.rso.auctions.catalog.lib.dto.CatalogQuery;

/** The public catalog of the current tenant: items everyone may see. */
public interface CatalogService {

  /** Returns a page of public items matching the query, most recently approved first. */
  CatalogItemPage browse(CatalogQuery query);

  /** Returns the item if everyone may see it. */
  Optional<CatalogItem> findPublic(UUID itemId);
}
