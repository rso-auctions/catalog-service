package si.fri.rso.auctions.catalog.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.agroal.api.AgroalDataSource;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.OptimisticLockException;
import java.sql.SQLException;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import si.fri.rso.auctions.catalog.persistence.models.ItemEntity;
import si.fri.rso.auctions.catalog.persistence.models.ItemState;
import si.fri.rso.auctions.catalog.support.ItemRows;
import si.fri.rso.auctions.catalog.tenancy.TenantScope;

/**
 * Two moderators review the same item at once: both pass the version check of their request, so only the
 * entity's own {@code @Version} check can stop the second. Proves that the second write fails with the exception the
 * REST layer maps to 409 VERSION_CONFLICT.
 */
@QuarkusTest
class ItemConcurrencyTest {

  @Inject AgroalDataSource dataSource;
  @Inject TenantScope tenantScope;
  @Inject ItemRepository itemRepository;

  @BeforeEach
  void cleanUp() throws SQLException {
    ItemRows.deleteAll(dataSource, "avto");
  }

  @Test
  void secondOfTwoConcurrentReviewsFails() throws SQLException {
    UUID id = ItemRows.insert(dataSource, "avto", "seller-1", "Golf", "PENDING_REVIEW", null);
    assertThrows(
        OptimisticLockException.class,
        () ->
            tenantScope.run(
                "avto",
                () ->
                    QuarkusTransaction.requiringNew()
                        .run(
                            () -> {
                              ItemEntity first = itemRepository.findById(id);
                              // The other moderator approves and commits in between.
                              QuarkusTransaction.requiringNew()
                                  .run(() -> itemRepository.findById(id).approve("moderator-2", 0, Instant.now()));
                              first.reject("moderator-1", "Ne", 0, Instant.now());
                              itemRepository.flush();
                            })));
    ItemState stored =
        tenantScope.call(
            "avto", () -> QuarkusTransaction.requiringNew().call(() -> itemRepository.findById(id).getStatus()));
    assertEquals(ItemState.APPROVED, stored);
  }
}
