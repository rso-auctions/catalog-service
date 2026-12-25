package si.fri.rso.auctions.catalog.exceptions;

/** Too many photos are being stored or read at this moment; a later attempt will succeed. */
public class PhotosBusyException extends RuntimeException {

  public PhotosBusyException() {
    super("Too many photos at once. Try again in a few seconds.");
  }
}
