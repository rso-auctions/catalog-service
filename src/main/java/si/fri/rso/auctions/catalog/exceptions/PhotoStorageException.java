package si.fri.rso.auctions.catalog.exceptions;

/** Blob Storage is not configured or does not answer. */
public class PhotoStorageException extends RuntimeException {

  public PhotoStorageException(String message, Throwable cause) {
    super(message, cause);
  }
}
