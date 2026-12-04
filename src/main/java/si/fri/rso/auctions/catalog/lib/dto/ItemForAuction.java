package si.fri.rso.auctions.catalog.lib.dto;

import java.util.UUID;

/**
 * The part of an item that auction-service needs to schedule an auction (gRPC GetItemForAuction).
 *
 * @param thumbnailUrl stable public URL of the thumbnail, or {@code null} if the item has no photo
 */
public record ItemForAuction(
    UUID id, String sellerId, String title, String categoryCode, ItemStatus status, String thumbnailUrl) {}
