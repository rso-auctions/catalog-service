package si.fri.rso.auctions.catalog.lib.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * A moderator's rejection; the seller sees the reason and can correct the item.
 *
 * @param version the item's version the moderator reviewed
 */
public record ItemRejectRequest(
    @Schema(required = true, examples = "1") @NotNull Long version,
    @Schema(required = true, maxLength = 1000, examples = "Na fotografiji ni prodajanega vozila.")
        @NotBlank
        @Size(max = 1000)
        String reason) {}
