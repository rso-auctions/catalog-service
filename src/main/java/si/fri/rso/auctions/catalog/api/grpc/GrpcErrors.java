package si.fri.rso.auctions.catalog.api.grpc;

import io.grpc.Status;
import io.grpc.StatusException;
import io.grpc.StatusRuntimeException;
import java.sql.SQLException;
import java.sql.SQLTransientException;
import org.hibernate.exception.JDBCConnectionException;
import org.jboss.logging.Logger;
import si.fri.rso.auctions.catalog.exceptions.ItemNotFoundException;
import si.fri.rso.auctions.catalog.tenancy.UnknownTenantException;

/**
 * Maps exceptions of gRPC handlers to gRPC statuses, the counterpart of REST exception mappers. Clients see a status
 * and a short description, never exception class names or SQL: an unexpected error is logged here and leaves as
 * INTERNAL. A database that cannot be reached becomes UNAVAILABLE, the one status clients retry.
 */
final class GrpcErrors {

  private static final Logger LOG = Logger.getLogger(GrpcErrors.class);

  private GrpcErrors() {}

  static StatusException toStatusException(Throwable failure) {
    return toStatus(failure).asException();
  }

  static Status toStatus(Throwable failure) {
    if (failure instanceof StatusRuntimeException e) {
      return e.getStatus();
    }
    if (failure instanceof StatusException e) {
      return e.getStatus();
    }
    if (failure instanceof ItemNotFoundException e) {
      return Status.NOT_FOUND.withDescription(e.getMessage());
    }
    if (failure instanceof UnknownTenantException) {
      return Status.INVALID_ARGUMENT.withDescription("Unknown tenant in x-tenant-id.");
    }
    if (isDatabaseUnavailable(failure)) {
      LOG.warn("gRPC call failed: database unavailable", failure);
      return Status.UNAVAILABLE.withDescription("Service temporarily unavailable.");
    }
    LOG.error("gRPC call failed", failure);
    return Status.INTERNAL.withDescription("Internal error.");
  }

  /** Connection failures and timeouts anywhere in the cause chain (SQLState class 08 is "connection exception"). */
  static boolean isDatabaseUnavailable(Throwable failure) {
    for (Throwable t = failure; t != null; t = t.getCause()) {
      if (t instanceof JDBCConnectionException
          || t instanceof org.hibernate.QueryTimeoutException
          || t instanceof jakarta.persistence.QueryTimeoutException
          || t instanceof SQLTransientException) {
        return true;
      }
      if (t instanceof SQLException e && e.getSQLState() != null && e.getSQLState().startsWith("08")) {
        return true;
      }
      if (t.getCause() == t) {
        break;
      }
    }
    return false;
  }
}
