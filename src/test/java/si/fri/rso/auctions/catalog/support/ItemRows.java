package si.fri.rso.auctions.catalog.support;

import io.agroal.api.AgroalDataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import si.fri.rso.auctions.catalog.tenancy.TenantRegistry;

/** Writes items straight into a tenant schema, in any status (the API creates only drafts). Test use only. */
public final class ItemRows {

  /** Seed category, present in every tenant. */
  public static final UUID VEHICLES = UUID.fromString("8e3d4f50-483a-44d5-8b21-dab0b533e64b");

  private ItemRows() {}

  public static UUID insert(
      AgroalDataSource dataSource, String tenantId, String sellerId, String title, String status, String thumbnailUrl)
      throws SQLException {
    UUID id = UUID.randomUUID();
    String sql =
        "insert into "
            + TenantRegistry.schemaFor(tenantId)
            + ".items (id, seller_id, title, category_id, status, thumbnail_url, created_at, updated_at, version)"
            + " values (?, ?, ?, ?, ?, ?, now(), now(), 0)";
    try (Connection connection = dataSource.getConnection();
        PreparedStatement statement = connection.prepareStatement(sql)) {
      statement.setObject(1, id);
      statement.setString(2, sellerId);
      statement.setString(3, title);
      statement.setObject(4, VEHICLES);
      statement.setString(5, status);
      statement.setString(6, thumbnailUrl);
      statement.executeUpdate();
    }
    return id;
  }

  /** Deletes the items of every given tenant. */
  public static void deleteAll(AgroalDataSource dataSource, String... tenantIds) throws SQLException {
    try (Connection connection = dataSource.getConnection();
        Statement statement = connection.createStatement()) {
      for (String tenantId : tenantIds) {
        statement.execute("delete from " + TenantRegistry.schemaFor(tenantId) + ".items");
      }
    }
  }
}
