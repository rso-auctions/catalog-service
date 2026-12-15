package si.fri.rso.auctions.catalog.exceptions;

/** A rejection reason made only of whitespace, which Bean Validation's {@code @NotBlank} lets through. */
public class BlankRejectionReasonException extends RuntimeException {

  public BlankRejectionReasonException() {
    super("reason: must not be blank");
  }
}
