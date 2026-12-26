package si.fri.rso.auctions.catalog.persistence.models;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.DynamicUpdate;
import si.fri.rso.auctions.catalog.exceptions.InvalidItemTransitionException;
import si.fri.rso.auctions.catalog.exceptions.ItemVersionConflictException;
import si.fri.rso.auctions.catalog.persistence.models.common.BaseEntity;

/**
 * Item a seller lists in the catalog and may put up for auction once a moderator approves it. Updates write only the
 * columns that changed, so they never overwrite the outcome of the photo check, which arrives in the background.
 */
@Entity
@DynamicUpdate
@Table(name = "items")
public class ItemEntity extends BaseEntity {

  /** Keycloak user id ({@code sub} claim) of the seller. */
  @NotBlank
  @Size(max = 64)
  @Column(name = "seller_id", nullable = false, length = 64)
  private String sellerId;

  @NotBlank
  @Size(max = 200)
  @Column(name = "title", nullable = false, length = 200)
  private String title;

  @Size(max = 4000)
  @Column(name = "description", length = 4000)
  private String description;

  @NotNull
  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "category_id", nullable = false)
  private CategoryEntity category;

  @NotNull
  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 24)
  private ItemState status = ItemState.DRAFT;

  /** The photo in Blob Storage; null without one. Every upload gets a new id, so its URLs never change content. */
  @Column(name = "photo_id")
  private UUID photoId;

  /** Outcome of the automatic check of the photo; null until there is one. Written by the repository alone. */
  @Enumerated(EnumType.STRING)
  @Column(name = "photo_check", length = 16)
  private PhotoCheckResult photoCheck;

  /** What the check found, separated by commas; null if nothing. */
  @Column(name = "photo_concerns", length = 64)
  private String photoConcerns;

  /** The photo the outcome is about; for any other photo it does not count. */
  @Column(name = "checked_photo_id")
  private UUID checkedPhotoId;

  /** Why the moderator rejected the item; cleared when it is submitted again. */
  @Size(max = 1000)
  @Column(name = "rejection_reason", length = 1000)
  private String rejectionReason;

  /** When the seller last submitted the item for review; the moderation queue is ordered by it. */
  @Column(name = "submitted_at")
  private Instant submittedAt;

  /** Keycloak user id of the moderator who last approved or rejected the item. */
  @Size(max = 64)
  @Column(name = "reviewed_by", length = 64)
  private String reviewedBy;

  @Column(name = "reviewed_at")
  private Instant reviewedAt;

  /** The item's latest auction in auction-service, or {@code null}; tells repeated events of an earlier one apart. */
  @Column(name = "auction_id")
  private UUID auctionId;

  /**
   * Moves the item to {@code target} if the life cycle allows it ({@link ItemState#canMoveTo}). Every status change
   * goes through here. For changes by users, see {@link #moveTo(ItemState, long)}.
   *
   * @throws InvalidItemTransitionException if the item cannot go from its status to {@code target}
   */
  public void moveTo(ItemState target) {
    requireTransition(target);
    status = target;
  }

  /**
   * Like {@link #moveTo(ItemState)}, for a change a user made from what they saw: refused also if the item changed
   * since (optimistic locking across requests; the entity's own {@code @Version} check only catches changes made
   * during the same transaction). The status is checked first, as it says more: a second click on "submit" learns
   * that the item is already submitted, not merely that it changed.
   *
   * @throws InvalidItemTransitionException if the item cannot go from its status to {@code target}
   * @throws ItemVersionConflictException if the item's version is not {@code expectedVersion}
   */
  public void moveTo(ItemState target, long expectedVersion) {
    requireTransition(target);
    requireVersion(expectedVersion);
    status = target;
  }

  /**
   * Refuses a change based on an older version of the item.
   *
   * @throws ItemVersionConflictException if the item's version is not {@code expected}
   */
  public void requireVersion(long expected) {
    if (getVersion() == null || getVersion() != expected) {
      throw new ItemVersionConflictException(getId());
    }
  }

  /** Puts the seller's draft into the moderation queue. */
  public void submit(long expectedVersion, Instant now) {
    moveTo(ItemState.PENDING_REVIEW, expectedVersion);
    submittedAt = now;
    rejectionReason = null;
    if (photoCheck == PhotoCheckResult.NOT_CHECKED) {
      // Submitting again is another chance for a check that failed.
      photoCheck = null;
    }
  }

  /** Takes the item out of the moderation queue, back to a draft the seller can edit. */
  public void withdraw(long expectedVersion) {
    moveTo(ItemState.DRAFT, expectedVersion);
  }

  public void approve(String moderatorId, long expectedVersion, Instant now) {
    moveTo(ItemState.APPROVED, expectedVersion);
    review(moderatorId, now);
  }

  public void reject(String moderatorId, String reason, long expectedVersion, Instant now) {
    moveTo(ItemState.REJECTED, expectedVersion);
    rejectionReason = reason;
    review(moderatorId, now);
  }

  /** An auction of the item was scheduled. */
  public void putInAuction(UUID auctionId) {
    moveTo(ItemState.IN_AUCTION);
    this.auctionId = auctionId;
  }

  /** The item's auction is over: sold, or approved again so that the seller can auction it once more. */
  public void endAuction(UUID auctionId, boolean sold) {
    moveTo(sold ? ItemState.SOLD : ItemState.APPROVED);
    this.auctionId = auctionId;
  }

  private void requireTransition(ItemState target) {
    if (!status.canMoveTo(target)) {
      throw new InvalidItemTransitionException(getId(), status, target);
    }
  }

  private void review(String moderatorId, Instant now) {
    reviewedBy = moderatorId;
    reviewedAt = now;
  }

  public String getSellerId() {
    return sellerId;
  }

  public void setSellerId(String sellerId) {
    this.sellerId = sellerId;
  }

  public String getTitle() {
    return title;
  }

  public void setTitle(String title) {
    this.title = title;
  }

  public String getDescription() {
    return description;
  }

  public void setDescription(String description) {
    this.description = description;
  }

  public CategoryEntity getCategory() {
    return category;
  }

  public void setCategory(CategoryEntity category) {
    this.category = category;
  }

  public ItemState getStatus() {
    return status;
  }


  public UUID getPhotoId() {
    return photoId;
  }

  public void setPhotoId(UUID photoId) {
    this.photoId = photoId;
  }

  /** Outcome of the check of the current photo; null until there is one. */
  public PhotoCheckResult getPhotoCheck() {
    return isCurrentPhotoChecked() ? photoCheck : null;
  }

  public String getPhotoConcerns() {
    return isCurrentPhotoChecked() ? photoConcerns : null;
  }

  private boolean isCurrentPhotoChecked() {
    return photoId != null && photoId.equals(checkedPhotoId);
  }

  /** Whether the photo has to be checked: there is one, and no earlier check said what is in it. */
  public boolean needsPhotoCheck() {
    return photoId != null && getPhotoCheck() == null;
  }

  public String getRejectionReason() {
    return rejectionReason;
  }

  public Instant getSubmittedAt() {
    return submittedAt;
  }

  public String getReviewedBy() {
    return reviewedBy;
  }

  public Instant getReviewedAt() {
    return reviewedAt;
  }

  public UUID getAuctionId() {
    return auctionId;
  }
}
