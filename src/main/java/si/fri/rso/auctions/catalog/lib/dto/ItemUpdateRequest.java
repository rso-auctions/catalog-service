package si.fri.rso.auctions.catalog.lib.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * New content of a draft or rejected item, replacing the old one.
 *
 * @param version the item's version the change is based on; if the item changed since, the update is refused
 */
public record ItemUpdateRequest(
    @Schema(required = true, maxLength = 200, examples = "Volkswagen Golf 1.6 TDI, 2016") @NotBlank @Size(max = 200)
        String title,
    @Schema(maxLength = 4000, examples = "Redno servisiran, 142.000 km.") @Size(max = 4000) String description,
    @Schema(required = true, examples = "8e3d4f50-483a-44d5-8b21-dab0b533e64b") @NotNull UUID categoryId,
    @Schema(required = true, examples = "0") @NotNull Long version) {}
