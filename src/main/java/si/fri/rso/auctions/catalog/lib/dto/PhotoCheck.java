package si.fri.rso.auctions.catalog.lib.dto;

import java.util.List;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** Hint for the moderator from the automatic check of the photo. It never decides about the item. */
public record PhotoCheck(
    @Schema(required = true) PhotoCheckStatus status,
    @Schema(required = true, description = "What was found; empty unless FLAGGED") List<PhotoConcern> concerns) {}
