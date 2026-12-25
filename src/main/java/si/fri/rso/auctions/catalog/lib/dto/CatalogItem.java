package si.fri.rso.auctions.catalog.lib.dto;

import java.time.Instant;
import java.util.UUID;
import org.eclipse.microprofile.graphql.Description;
import org.eclipse.microprofile.graphql.Id;
import org.eclipse.microprofile.graphql.NonNull;

/**
 * An item as the public catalog shows it: only what everyone may see. Separate from the REST {@link Item}, which
 * carries the seller's and moderators' fields.
 */
@Description("An item in the public catalog.")
public record CatalogItem(
    @Id @NonNull UUID id,
    @NonNull String title,
    String description,
    @NonNull Category category,
    @NonNull PublicItemStatus status,
    @Description("Path of the photo's thumbnail (400 px); null without a photo") String thumbnailUrl,
    @Description("Path of the photo in full view (1600 px); null without a photo") String photoUrl,
    @Description("When a moderator approved the item") Instant approvedAt) {}
