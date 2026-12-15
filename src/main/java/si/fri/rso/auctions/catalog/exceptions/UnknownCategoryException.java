package si.fri.rso.auctions.catalog.exceptions;

import java.util.UUID;

/** The tenant has no category with the given id. */
public class UnknownCategoryException extends RuntimeException {

  public UnknownCategoryException(UUID categoryId) {
    super("Unknown category " + categoryId + ".");
  }
}
