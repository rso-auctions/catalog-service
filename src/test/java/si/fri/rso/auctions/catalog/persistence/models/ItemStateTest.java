package si.fri.rso.auctions.catalog.persistence.models;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ItemStateTest {

  /** The whole life cycle; a change to it has to change this table too. */
  private static final Map<ItemState, Set<ItemState>> ALLOWED =
      Map.of(
          ItemState.DRAFT, EnumSet.of(ItemState.PENDING_REVIEW),
          ItemState.PENDING_REVIEW, EnumSet.of(ItemState.APPROVED, ItemState.REJECTED, ItemState.DRAFT),
          ItemState.REJECTED, EnumSet.of(ItemState.DRAFT),
          ItemState.APPROVED, EnumSet.of(ItemState.IN_AUCTION),
          ItemState.IN_AUCTION, EnumSet.of(ItemState.SOLD, ItemState.APPROVED),
          ItemState.SOLD, EnumSet.noneOf(ItemState.class));

  @Test
  void allowsExactlyTheLifeCycleTransitions() {
    for (ItemState from : ItemState.values()) {
      Set<ItemState> actual = EnumSet.noneOf(ItemState.class);
      for (ItemState to : ItemState.values()) {
        if (from.canMoveTo(to)) {
          actual.add(to);
        }
      }
      assertEquals(ALLOWED.get(from), actual, "from " + from);
    }
  }
}
