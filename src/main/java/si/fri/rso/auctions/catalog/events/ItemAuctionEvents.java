package si.fri.rso.auctions.catalog.events;

import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.UUID;
import java.util.function.Consumer;
import org.jboss.logging.Logger;
import si.fri.rso.auctions.catalog.persistence.ItemRepository;
import si.fri.rso.auctions.catalog.persistence.models.ItemEntity;
import si.fri.rso.auctions.catalog.persistence.models.ItemState;
import si.fri.rso.auctions.catalog.tenancy.TenantScope;

/**
 * What auction-service's events change in the catalog. Every handler is idempotent: the same event delivered twice
 * (redelivery after a crash) changes nothing the second time.
 */
@ApplicationScoped
public class ItemAuctionEvents {

  private static final Logger LOG = Logger.getLogger(ItemAuctionEvents.class);

  private final ItemRepository items;
  private final TenantScope tenantScope;

  public ItemAuctionEvents(ItemRepository items, TenantScope tenantScope) {
    this.items = items;
    this.tenantScope = tenantScope;
  }

  /** An auction of the item was scheduled: the item is IN_AUCTION, so it can neither be edited nor auctioned twice. */
  public void auctionScheduled(String tenantId, UUID itemId, UUID auctionId) {
    change(
        tenantId,
        itemId,
        auctionId,
        item -> {
          if (auctionId.equals(item.getAuctionId())) {
            // Delivered again; the auction may even be over by now.
            LOG.debugf("Auction %s: already applied to item %s", auctionId, itemId);
          } else if (item.getStatus() == ItemState.APPROVED) {
            item.putInAuction(auctionId);
            LOG.infof("Auction %s: item %s of tenant %s is in auction", auctionId, itemId, tenantId);
          } else if (item.getStatus() == ItemState.IN_AUCTION && item.getAuctionId() == null) {
            LOG.debugf("Auction %s: item %s is already in auction", auctionId, itemId);
          } else {
            // Changed between auction-service's check and the event: nothing to move.
            LOG.warnf(
                "Auction %s: item %s is %s, not APPROVED; left as it is", auctionId, itemId, item.getStatus());
          }
        });
  }

  /** The auction of the item is over: the item is SOLD, or APPROVED again, so the seller can put it up once more. */
  public void auctionEnded(String tenantId, UUID itemId, UUID auctionId, boolean sold) {
    change(
        tenantId,
        itemId,
        auctionId,
        item -> {
          boolean sameAuction = item.getAuctionId() == null || item.getAuctionId().equals(auctionId);
          if (item.getStatus() == ItemState.IN_AUCTION && sameAuction) {
            item.endAuction(auctionId, sold);
            LOG.infof("Auction %s: item %s of tenant %s is %s", auctionId, itemId, tenantId, item.getStatus());
          } else {
            // Delivered again: the item is sold, approved, or already in its next auction.
            LOG.debugf("Auction %s: its end does not change item %s (%s)", auctionId, itemId, item.getStatus());
          }
        });
  }

  private void change(String tenantId, UUID itemId, UUID auctionId, Consumer<ItemEntity> change) {
    tenantScope.run(
        tenantId,
        () ->
            QuarkusTransaction.requiringNew()
                .run(
                    () -> {
                      ItemEntity item = items.findById(itemId);
                      if (item == null) {
                        LOG.warnf("Auction %s: item %s of tenant %s does not exist", auctionId, itemId, tenantId);
                        return;
                      }
                      change.accept(item);
                    }));
  }
}
