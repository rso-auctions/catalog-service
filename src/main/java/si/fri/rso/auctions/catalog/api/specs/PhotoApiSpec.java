package si.fri.rso.auctions.catalog.api.specs;

import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.io.InputStream;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.parameters.RequestBody;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirement;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import si.fri.rso.auctions.catalog.api.specs.common.TenantApiResponses;
import si.fri.rso.auctions.catalog.lib.dto.ErrorResponse;
import si.fri.rso.auctions.catalog.lib.dto.Item;
import si.fri.rso.auctions.catalog.photos.PhotoSize;

/**
 * API spec for the photos of items; roles as in {@link ItemApiSpec}. The class has the same path as that one: JAX-RS picks
 * the class first, so a longer path here would hide the items' own endpoints.
 */
@Tag(name = "Photos", description = "One photo per item, shown in two sizes.")
@Path("/api/v1")
public interface PhotoApiSpec {

  @Operation(
      summary = "Set or replace the item's photo",
      description =
          "JPEG, PNG or WebP of at most 5 MB, as the request body. The sizes for display are made in the background,"
              + " usually within seconds. A rejected item becomes a draft again. Role seller, only the item's owner.")
  @SecurityRequirement(name = ItemApiSpec.BEARER)
  @RequestBody(
      required = true,
      content = {
        @Content(mediaType = "image/jpeg", schema = @Schema(type = SchemaType.STRING, format = "binary")),
        @Content(mediaType = "image/png", schema = @Schema(type = SchemaType.STRING, format = "binary")),
        @Content(mediaType = "image/webp", schema = @Schema(type = SchemaType.STRING, format = "binary"))
      })
  @APIResponse(
      responseCode = "200",
      description = "The item with its new photo",
      content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = Item.class)))
  @APIResponse(
      responseCode = "400",
      description =
          "Not an accepted image or too big (INVALID_PHOTO), version missing (VALIDATION_FAILED), or missing or unknown"
              + " tenant (TENANT_MISSING, TENANT_UNKNOWN)",
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @APIResponse(responseCode = "401", description = ItemApiSpec.UNAUTHORIZED)
  @APIResponse(
      responseCode = "403",
      description = ItemApiSpec.FORBIDDEN_OWNER,
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @APIResponse(
      responseCode = "404",
      description = ItemApiSpec.NOT_FOUND,
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @APIResponse(
      responseCode = "409",
      description =
          "The item is under review or already approved (ITEM_NOT_EDITABLE), or changed since the given version"
              + " (VERSION_CONFLICT)",
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @APIResponse(responseCode = "413", description = "Bigger than 10 MB; refused before it is read, without a body")
  @APIResponse(
      responseCode = "415",
      description = "The Content-Type is none of the accepted ones (UNSUPPORTED_MEDIA_TYPE)",
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @APIResponse(
      responseCode = "503",
      description =
          "Blob Storage does not answer (PHOTOS_UNAVAILABLE) or too many uploads are running (PHOTOS_BUSY); the item is"
              + " unchanged",
      content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
  @PUT
  @Path("/items/{id}/photo")
  @Consumes({"image/jpeg", "image/png", "image/webp"})
  @Produces(MediaType.APPLICATION_JSON)
  Item upload(
      @PathParam("id") UUID id,
      @Parameter(description = "The item's version the change is based on", example = "0") @QueryParam("version") @NotNull
          Long version,
      InputStream photo);

  @Operation(
      summary = "Get the photo",
      description =
          "The address is in the item (thumbnailUrl, photoUrl). It needs no token, so that pages can show it; for an"
              + " item that is not public yet it is known only to those who may see the item. Every photo has its own"
              + " address, so browsers keep it for good.")
  @TenantApiResponses
  @APIResponse(
      responseCode = "200",
      description = "The image, without the original's metadata",
      content = @Content(mediaType = "image/webp", schema = @Schema(type = SchemaType.STRING, format = "binary")))
  @APIResponse(
      responseCode = "404",
      description = "No such photo, or its sizes are still being made (PHOTO_NOT_READY)",
      content =
          @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ErrorResponse.class)))
  @APIResponse(
      responseCode = "503",
      description = "Blob Storage does not answer (PHOTOS_UNAVAILABLE) or too many photos are being read (PHOTOS_BUSY)",
      content =
          @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ErrorResponse.class)))
  @GET
  @Path("/items/{id}/photos/{photoId}/{size}")
  Response get(
      @PathParam("id") UUID id,
      @PathParam("photoId") UUID photoId,
      @Parameter(description = "thumbnail (400 px) or large (1600 px)") @PathParam("size") PhotoSize size);
}
