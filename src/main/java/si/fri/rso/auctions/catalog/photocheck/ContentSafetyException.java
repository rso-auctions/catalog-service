package si.fri.rso.auctions.catalog.photocheck;

/** Content Safety gave no usable answer. */
public class ContentSafetyException extends RuntimeException {

  public ContentSafetyException(String message, Throwable cause) {
    super(message, cause);
  }

  /** Another try may help: no connection, a timeout, too many requests, or a failure on the other side. */
  public static class Temporary extends ContentSafetyException {
    public Temporary(String message, Throwable cause) {
      super(message, cause);
    }
  }
}
