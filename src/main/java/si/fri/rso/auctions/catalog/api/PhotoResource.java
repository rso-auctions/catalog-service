package si.fri.rso.auctions.catalog.api;

import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.io.InputStream;
import java.util.UUID;
import si.fri.rso.auctions.catalog.api.specs.PhotoApiSpec;
import si.fri.rso.auctions.catalog.lib.dto.ErrorResponse;
import si.fri.rso.auctions.catalog.lib.dto.Item;
import si.fri.rso.auctions.catalog.photos.PhotoSize;
import si.fri.rso.auctions.catalog.photos.StoredPhoto;
import si.fri.rso.auctions.catalog.security.Roles;
import si.fri.rso.auctions.catalog.service.PhotoService;

/** REST endpoints for photos. */
public class PhotoResource implements PhotoApiSpec {

  private final PhotoService photoService;

  public PhotoResource(PhotoService photoService) {
    this.photoService = photoService;
  }

  @Override
  @RolesAllowed(Roles.SELLER)
  public Item upload(UUID id, Long version, InputStream photo) {
    return photoService.upload(id, version, photo);
  }

  @Override
  public Response get(UUID id, UUID photoId, PhotoSize size) {
    return photoService.find(id, photoId, size).map(PhotoResource::found).orElseGet(PhotoResource::notReady);
  }

  private static Response found(StoredPhoto photo) {
    return Response.ok(photo.content(), photo.mediaType())
        .header(HttpHeaders.CACHE_CONTROL, "public, max-age=31536000, immutable")
        .header("X-Content-Type-Options", "nosniff")
        .build();
  }

  private static Response notReady() {
    return Response.status(Response.Status.NOT_FOUND)
        .type(MediaType.APPLICATION_JSON_TYPE)
        .header(HttpHeaders.CACHE_CONTROL, "no-store")
        .entity(new ErrorResponse("PHOTO_NOT_READY", "No such photo, or it is still being prepared."))
        .build();
  }
}
