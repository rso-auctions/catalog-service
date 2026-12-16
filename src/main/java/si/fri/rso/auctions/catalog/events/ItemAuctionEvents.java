package si.fri.rso.auctions.catalog.events;

import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.UUID;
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
                      switch (item.getStatus()) {
                        case IN_AUCTION -> LOG.debugf("Auction %s: item %s is already in auction", auctionId, itemId);
                        case APPROVED -> {
                          item.moveTo(ItemState.IN_AUCTION);
                          LOG.infof("Auction %s: item %s of tenant %s is in auction", auctionId, itemId, tenantId);
                        }
                        // Changed between auction-service's check and the event (withdrawn, sold): nothing to move.
                        default ->
                            LOG.warnf(
                                "Auction %s: item %s is %s, not APPROVED; left as it is",
                                auctionId,
                                itemId,
                                item.getStatus());
                      }
                    }));
  }
}
