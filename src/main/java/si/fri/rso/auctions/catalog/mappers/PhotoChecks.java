package si.fri.rso.auctions.catalog.mappers;

import jakarta.enterprise.context.ApplicationScoped;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.mapstruct.Named;
import si.fri.rso.auctions.catalog.lib.dto.PhotoCheck;
import si.fri.rso.auctions.catalog.lib.dto.PhotoCheckStatus;
import si.fri.rso.auctions.catalog.lib.dto.PhotoConcern;
import si.fri.rso.auctions.catalog.persistence.models.ItemEntity;

/** The outcome of the automatic check, as the moderator gets it. */
@ApplicationScoped
public class PhotoChecks {

  /**
   * Longer than a check takes. An outcome that is not there by then was probably lost, e.g. with a pod that stopped; if
   * it only waited in a long queue, it still replaces "not checked" when it comes.
   */
  private static final Duration LONGEST = Duration.ofMinutes(3);

  @Named("photoCheck")
  public PhotoCheck photoCheck(ItemEntity item) {
    if (item.getPhotoId() == null) {
      return null;
    }
    return new PhotoCheck(status(item), concerns(item.getPhotoConcerns()));
  }

  private static PhotoCheckStatus status(ItemEntity item) {
    return switch (item.getPhotoCheck()) {
      case CLEAR -> PhotoCheckStatus.CLEAR;
      case FLAGGED -> PhotoCheckStatus.FLAGGED;
      case NOT_CHECKED -> PhotoCheckStatus.NOT_CHECKED;
      case null ->
          item.getSubmittedAt() != null && item.getSubmittedAt().isAfter(Instant.now().minus(LONGEST))
              ? PhotoCheckStatus.IN_PROGRESS
              : PhotoCheckStatus.NOT_CHECKED;
    };
  }

  private static List<PhotoConcern> concerns(String names) {
    return names == null ? List.of() : Arrays.stream(names.split(",")).map(PhotoConcern::valueOf).toList();
  }
}
