package si.fri.rso.auctions.catalog.mappers;

import jakarta.enterprise.context.ApplicationScoped;
import java.util.UUID;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.mapstruct.Named;
import si.fri.rso.auctions.catalog.persistence.models.ItemEntity;

/**
 * Public addresses of an item's photo, as paths on the tenant's own host: the browser asks the gateway, never Blob
 * Storage. They stay the same for as long as the item has this photo, so events may carry them.
 */
@ApplicationScoped
public class PhotoUrls {

  @ConfigProperty(name = "quarkus.http.root-path")
  String rootPath;

  @Named("thumbnailUrl")
  public String thumbnail(ItemEntity item) {
    return url(item, "thumbnail");
  }

  @Named("photoUrl")
  public String large(ItemEntity item) {
    return url(item, "large");
  }

  private String url(ItemEntity item, String size) {
    UUID photoId = item.getPhotoId();
    return photoId == null ? null : rootPath + "/api/v1/items/" + item.getId() + "/photos/" + photoId + "/" + size;
  }
}
