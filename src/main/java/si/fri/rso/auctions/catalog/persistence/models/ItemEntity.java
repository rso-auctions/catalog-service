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
import si.fri.rso.auctions.catalog.persistence.models.common.BaseEntity;

/** Item a seller lists in the catalog and may put up for auction once a moderator approves it. */
@Entity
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
  private ItemState status;

  @Size(max = 1024)
  @Column(name = "thumbnail_url", length = 1024)
  private String thumbnailUrl;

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

  public void setStatus(ItemState status) {
    this.status = status;
  }

  public String getThumbnailUrl() {
    return thumbnailUrl;
  }

  public void setThumbnailUrl(String thumbnailUrl) {
    this.thumbnailUrl = thumbnailUrl;
  }
}
