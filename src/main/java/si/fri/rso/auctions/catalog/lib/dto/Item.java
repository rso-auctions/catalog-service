package si.fri.rso.auctions.catalog.lib.dto;

import java.time.Instant;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * Item as exposed through the API.
 *
 * @param version optimistic-locking version; an update must send the version it was based on
 */
public record Item(
    @Schema(required = true, examples = "3f1c2a9e-5b7d-4e8f-9a01-23456789abcd") UUID id,
    @Schema(
            required = true,
            description = "Keycloak user id of the seller",
            examples = "93236ed8-803f-4a10-8b31-44cabad76853")
        String sellerId,
    @Schema(required = true, examples = "Volkswagen Golf 1.6 TDI, 2016") String title,
    @Schema(examples = "Redno servisiran, 142.000 km.") String description,
    @Schema(required = true, examples = "8e3d4f50-483a-44d5-8b21-dab0b533e64b") UUID categoryId,
    @Schema(required = true, examples = "VEHICLES") String categoryCode,
    @Schema(required = true) ItemStatus status,
    @Schema(
            description = "Path of the photo's thumbnail (400 px); null without a photo",
            examples = "/catalog/api/v1/items/3f1c2a9e-5b7d-4e8f-9a01-23456789abcd/photos/0f8fad5b-d9cb-469f-a165-70867728950e/thumbnail")
        String thumbnailUrl,
    @Schema(description = "Path of the photo in full view (1600 px); null without a photo") String photoUrl,
    @Schema(description = "Outcome of the automatic check of the photo; only in the moderation queue, null without a photo")
        PhotoCheck photoCheck,
    @Schema(description = "Why a moderator rejected the item; set only while it is rejected or edited after that")
        String rejectionReason,
    @Schema(description = "When the seller last submitted the item for review") Instant submittedAt,
    @Schema(required = true) Instant createdAt,
    @Schema(required = true) Instant updatedAt,
    @Schema(required = true, examples = "0") long version) {}
