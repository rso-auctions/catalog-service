package si.fri.rso.auctions.catalog.photocheck;

import si.fri.rso.auctions.catalog.photos.PhotoKey;

/** An item was submitted for review with a photo that has not been checked yet. */
public record PhotoSubmitted(PhotoKey key) {}
