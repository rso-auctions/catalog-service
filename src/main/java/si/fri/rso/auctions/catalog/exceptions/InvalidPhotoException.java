package si.fri.rso.auctions.catalog.exceptions;

/** The uploaded file is not an image this service accepts. */
public class InvalidPhotoException extends RuntimeException {

  public InvalidPhotoException(String message) {
    super(message);
  }
}
