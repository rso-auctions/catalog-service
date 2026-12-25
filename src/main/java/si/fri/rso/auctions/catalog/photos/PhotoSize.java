package si.fri.rso.auctions.catalog.photos;

/** The versions of a photo that the thumbnail function makes and everyone may see; the original stays private. */
public enum PhotoSize {
  THUMBNAIL,
  LARGE;

  /** As in the path of the API and in the blob's name. */
  public String pathName() {
    return name().toLowerCase(java.util.Locale.ROOT);
  }

  /** For the path parameter: "thumbnail" or "large"; anything else is an unknown path (404). */
  public static PhotoSize fromString(String pathName) {
    for (PhotoSize size : values()) {
      if (size.pathName().equals(pathName)) {
        return size;
      }
    }
    throw new IllegalArgumentException("Unknown photo size.");
  }
}
