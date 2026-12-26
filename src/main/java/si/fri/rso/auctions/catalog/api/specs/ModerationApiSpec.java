package si.fri.rso.auctions.catalog.api.specs;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirement;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import si.fri.rso.auctions.catalog.api.specs.common.TenantApiResponses;
import si.fri.rso.auctions.catalog.lib.dto.ErrorResponse;
import si.fri.rso.auctions.catalog.lib.dto.Item;
import si.fri.rso.auctions.catalog.lib.dto.ItemRejectRequest;
import si.fri.rso.auctions.catalog.lib.dto.ItemVersionRequest;

/** API spec for moderators: the queue of submitted items, and approving or rejecting them. All need role moderator. */
@Tag(name = "Moderation", description = "Review of submitted items by the tenant's moderators.")
@Path("/api/v1/moderation")
@Produces(MediaType.APPLICATION_JSON)
@SecurityRequirement(name = ItemApiSpec.BEARER)
public interface ModerationApiSpec {

  String FORBIDDEN =
      "Role moderator missing, another tenant (TENANT_MISMATCH), or the moderator's own item (OWN_ITEM)";
  String BAD_REJECT_REQUEST =
      "Version or reason missing, reason too long, or malformed body (VALIDATION_FAILED, MALFORMED_REQUEST), or"
          + " missing or unknown tenant (TENANT_MISSING, TENANT_UNKNOWN)";
  String CONFLICT =
      "Item is not waiting for review (INVALID_STATUS_TRANSITION), or changed since the given version"
          + " (VERSION_CONFLICT)";

  @Operation(
      summary = "List items waiting for review",
      description =
          "Items in PENDING_REVIEW, longest waiting first, without the moderator's own (another moderator reviews"
              + " those). With a hint from the automatic check of the photo (photoCheck). Role moderator.")
  @TenantApiResponses
  @APIResponse(
      responseCode = "200",
      description = "The moderation queue",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_JSON,
              schema = @Schema(type = SchemaType.ARRAY, implementation = Item.class)))
  @APIResponse(responseCode = "401", description = ItemApiSpec.UNAUTHORIZED)
  @APIResponse(
      responseCode = "403",
      description = "Role moderator missing, or the user belongs to another tenant (TENANT_MISMATCH)",
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @GET
  @Path("/items")
  List<Item> listPending();

  @Operation(
      summary = "Approve an item",
      description = "Approves a submitted item; it can then be put up for auction. Role moderator.")
  @APIResponse(
      responseCode = "200",
      description = "The approved item",
      content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = Item.class)))
  @APIResponse(
      responseCode = "400",
      description = ItemApiSpec.BAD_ACTION_REQUEST,
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @APIResponse(responseCode = "401", description = ItemApiSpec.UNAUTHORIZED)
  @APIResponse(
      responseCode = "403",
      description = FORBIDDEN,
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @APIResponse(
      responseCode = "404",
      description = "No such item (ITEM_NOT_FOUND)",
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @APIResponse(
      responseCode = "409",
      description = CONFLICT,
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @POST
  @Path("/items/{id}/approve")
  @Consumes(MediaType.APPLICATION_JSON)
  Item approve(@PathParam("id") UUID id, @Valid @NotNull ItemVersionRequest request);

  @Operation(
      summary = "Reject an item",
      description =
          "Rejects a submitted item with a reason that the seller sees; the seller can correct it and submit it"
              + " again. Role moderator.")
  @APIResponse(
      responseCode = "200",
      description = "The rejected item",
      content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = Item.class)))
  @APIResponse(
      responseCode = "400",
      description = BAD_REJECT_REQUEST,
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @APIResponse(responseCode = "401", description = ItemApiSpec.UNAUTHORIZED)
  @APIResponse(
      responseCode = "403",
      description = FORBIDDEN,
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @APIResponse(
      responseCode = "404",
      description = "No such item (ITEM_NOT_FOUND)",
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @APIResponse(
      responseCode = "409",
      description = CONFLICT,
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @POST
  @Path("/items/{id}/reject")
  @Consumes(MediaType.APPLICATION_JSON)
  Item reject(@PathParam("id") UUID id, @Valid @NotNull ItemRejectRequest request);
}
