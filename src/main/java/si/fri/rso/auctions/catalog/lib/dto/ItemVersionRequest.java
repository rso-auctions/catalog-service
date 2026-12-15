package si.fri.rso.auctions.catalog.lib.dto;

import jakarta.validation.constraints.NotNull;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * An action on an item (submit, approve) that changes only its status.
 *
 * @param version the item's version the user saw; if the item changed since, the action is refused
 */
public record ItemVersionRequest(@Schema(required = true, examples = "0") @NotNull Long version) {}
