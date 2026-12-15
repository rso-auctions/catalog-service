package si.fri.rso.auctions.catalog.api.specs;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.headers.Header;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirement;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.jboss.resteasy.reactive.RestResponse;
import si.fri.rso.auctions.catalog.api.specs.common.TenantApiResponses;
import si.fri.rso.auctions.catalog.lib.dto.ErrorResponse;
import si.fri.rso.auctions.catalog.lib.dto.Item;
import si.fri.rso.auctions.catalog.lib.dto.ItemCreateRequest;
import si.fri.rso.auctions.catalog.lib.dto.ItemUpdateRequest;
import si.fri.rso.auctions.catalog.lib.dto.ItemVersionRequest;

/**
 * API spec for items: sellers create and edit their listings; anyone reads approved ones. The roles are enforced by
 * {@code @RolesAllowed} on the resource; {@code @SecurityRequirement} here only documents them, because SmallRye
 * OpenAPI reads the annotations of this interface, not of the implementation.
 */
@Tag(name = "Items", description = "Items that sellers list in the catalog.")
@Path("/api/v1")
@Produces(MediaType.APPLICATION_JSON)
public interface ItemApiSpec {

  /** Name of the bearer scheme set in application.properties. */
  String BEARER = "bearer";

  String BAD_REQUEST =
      "Invalid or malformed body (VALIDATION_FAILED, MALFORMED_REQUEST), unknown category (UNKNOWN_CATEGORY), or"
          + " missing or unknown tenant (TENANT_MISSING, TENANT_UNKNOWN)";
  String BAD_ACTION_REQUEST =
      "Version missing or malformed body (VALIDATION_FAILED, MALFORMED_REQUEST), or missing or unknown tenant"
          + " (TENANT_MISSING, TENANT_UNKNOWN)";
  String UNAUTHORIZED = "No valid access token";
  String FORBIDDEN_ROLE = "Role seller missing, or the user belongs to another tenant (TENANT_MISMATCH)";
  String FORBIDDEN_OWNER =
      "Role seller missing, another tenant (TENANT_MISMATCH), or another seller's item (NOT_ITEM_OWNER)";
  String NOT_FOUND = "No such item, or not visible to the user (ITEM_NOT_FOUND)";

  @Operation(summary = "Create an item", description = "Creates a draft item of the signed-in seller. Role seller.")
  @SecurityRequirement(name = BEARER)
  @APIResponse(
      responseCode = "201",
      description = "The new draft",
      headers = @Header(name = "Location", description = "URL of the new item"),
      content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = Item.class)))
  @APIResponse(
      responseCode = "400",
      description = BAD_REQUEST,
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @APIResponse(responseCode = "401", description = UNAUTHORIZED)
  @APIResponse(
      responseCode = "403",
      description = FORBIDDEN_ROLE,
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @POST
  @Path("/items")
  @Consumes(MediaType.APPLICATION_JSON)
  RestResponse<Item> create(@Valid @NotNull ItemCreateRequest request);

  @Operation(
      summary = "Get an item",
      description =
          "Approved, auctioned and sold items are public. Drafts, items under review and rejected items are seen"
              + " only by their seller and by moderators; for everyone else they do not exist (404). A token is"
              + " optional, but if one is sent it must be valid and of this tenant.")
  @TenantApiResponses
  @APIResponse(
      responseCode = "200",
      description = "The item",
      content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = Item.class)))
  @APIResponse(responseCode = "401", description = "An access token was sent but is not valid")
  @APIResponse(
      responseCode = "403",
      description = "The user belongs to another tenant (TENANT_MISMATCH)",
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @APIResponse(
      responseCode = "404",
      description = NOT_FOUND,
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @GET
  @Path("/items/{id}")
  Item get(@PathParam("id") UUID id);

  @Operation(
      summary = "List my items",
      description = "All items of the signed-in seller in every status, most recently changed first. Role seller.")
  @SecurityRequirement(name = BEARER)
  @TenantApiResponses
  @APIResponse(
      responseCode = "200",
      description = "The seller's items",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_JSON,
              schema = @Schema(type = SchemaType.ARRAY, implementation = Item.class)))
  @APIResponse(responseCode = "401", description = UNAUTHORIZED)
  @APIResponse(
      responseCode = "403",
      description = FORBIDDEN_ROLE,
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @GET
  @Path("/me/items")
  List<Item> listMine();

  @Operation(
      summary = "Update an item",
      description =
          "Replaces title, description and category of the seller's draft or rejected item; a rejected item becomes"
              + " a draft again. The request carries the version it is based on. Role seller.")
  @SecurityRequirement(name = BEARER)
  @APIResponse(
      responseCode = "200",
      description = "The updated item, with its new version",
      content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = Item.class)))
  @APIResponse(
      responseCode = "400",
      description = BAD_REQUEST,
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @APIResponse(responseCode = "401", description = UNAUTHORIZED)
  @APIResponse(
      responseCode = "403",
      description = FORBIDDEN_OWNER,
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @APIResponse(
      responseCode = "404",
      description = NOT_FOUND,
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @APIResponse(
      responseCode = "409",
      description =
          "Item no longer a draft or rejected (ITEM_NOT_EDITABLE), or changed since the given version"
              + " (VERSION_CONFLICT)",
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @PUT
  @Path("/items/{id}")
  @Consumes(MediaType.APPLICATION_JSON)
  Item update(@PathParam("id") UUID id, @Valid @NotNull ItemUpdateRequest request);

  @Operation(
      summary = "Submit an item for review",
      description =
          "Puts the seller's draft into the moderation queue (PENDING_REVIEW); it can no longer be edited until a"
              + " moderator rejects it. Role seller.")
  @SecurityRequirement(name = BEARER)
  @APIResponse(
      responseCode = "200",
      description = "The submitted item",
      content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = Item.class)))
  @APIResponse(
      responseCode = "400",
      description = BAD_ACTION_REQUEST,
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @APIResponse(responseCode = "401", description = UNAUTHORIZED)
  @APIResponse(
      responseCode = "403",
      description = FORBIDDEN_OWNER,
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @APIResponse(
      responseCode = "404",
      description = NOT_FOUND,
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @APIResponse(
      responseCode = "409",
      description =
          "Item is not a draft (INVALID_STATUS_TRANSITION), or changed since the given version"
              + " (VERSION_CONFLICT)",
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @POST
  @Path("/items/{id}/submit")
  @Consumes(MediaType.APPLICATION_JSON)
  Item submit(@PathParam("id") UUID id, @Valid @NotNull ItemVersionRequest request);

  @Operation(
      summary = "Withdraw an item from review",
      description = "Takes the seller's item out of the moderation queue, back to a draft. Role seller.")
  @SecurityRequirement(name = BEARER)
  @APIResponse(
      responseCode = "200",
      description = "The item, a draft again",
      content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = Item.class)))
  @APIResponse(
      responseCode = "400",
      description = BAD_ACTION_REQUEST,
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @APIResponse(responseCode = "401", description = UNAUTHORIZED)
  @APIResponse(
      responseCode = "403",
      description = FORBIDDEN_OWNER,
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @APIResponse(
      responseCode = "404",
      description = NOT_FOUND,
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @APIResponse(
      responseCode = "409",
      description =
          "Item is not waiting for review (INVALID_STATUS_TRANSITION), or changed since the given version"
              + " (VERSION_CONFLICT)",
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @POST
  @Path("/items/{id}/withdraw")
  @Consumes(MediaType.APPLICATION_JSON)
  Item withdraw(@PathParam("id") UUID id, @Valid @NotNull ItemVersionRequest request);

  @Operation(
      summary = "Delete an item",
      description =
          "Deletes the seller's item while it is a draft, rejected, or approved but not in an auction. An item under"
              + " review has to be withdrawn first. Role seller.")
  @SecurityRequirement(name = BEARER)
  @TenantApiResponses
  @APIResponse(responseCode = "204", description = "Deleted")
  @APIResponse(responseCode = "401", description = UNAUTHORIZED)
  @APIResponse(
      responseCode = "403",
      description = FORBIDDEN_OWNER,
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @APIResponse(
      responseCode = "404",
      description = NOT_FOUND,
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @APIResponse(
      responseCode = "409",
      description = "Item under review, in an auction or sold (ITEM_NOT_EDITABLE)",
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @DELETE
  @Path("/items/{id}")
  void delete(@PathParam("id") UUID id);
}
