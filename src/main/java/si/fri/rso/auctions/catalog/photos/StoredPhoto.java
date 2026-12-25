package si.fri.rso.auctions.catalog.photos;

/** A public version of a photo, well under a megabyte. */
public record StoredPhoto(byte[] content, String mediaType) {}
