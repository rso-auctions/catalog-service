package si.fri.rso.auctions.catalog.photos;

/** The item no longer has this photo: it was replaced, or the item was deleted. */
public record PhotoRemoved(PhotoKey key) {}
