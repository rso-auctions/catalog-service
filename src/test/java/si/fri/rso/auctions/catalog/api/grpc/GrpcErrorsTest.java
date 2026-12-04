package si.fri.rso.auctions.catalog.api.grpc;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.grpc.Status;
import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;
import java.util.UUID;
import org.hibernate.exception.JDBCConnectionException;
import org.junit.jupiter.api.Test;
import si.fri.rso.auctions.catalog.exceptions.ItemNotFoundException;

class GrpcErrorsTest {

  @Test
  void statusExceptionsKeepTheirStatus() {
    Status status = GrpcErrors.toStatus(Status.INVALID_ARGUMENT.withDescription("bad").asRuntimeException());

    assertEquals(Status.Code.INVALID_ARGUMENT, status.getCode());
    assertEquals("bad", status.getDescription());
  }

  @Test
  void missingItemIsNotFound() {
    assertEquals(
        Status.Code.NOT_FOUND, GrpcErrors.toStatus(new ItemNotFoundException(UUID.randomUUID())).getCode());
  }

  @Test
  void unreachableDatabaseIsUnavailable() {
    SQLException refused = new SQLException("Connection refused", "08001");
    RuntimeException wrapped = new RuntimeException(new JDBCConnectionException("could not connect", refused));

    assertEquals(Status.Code.UNAVAILABLE, GrpcErrors.toStatus(wrapped).getCode());
    assertEquals(Status.Code.UNAVAILABLE, GrpcErrors.toStatus(refused).getCode());
  }

  @Test
  void poolTimeoutIsUnavailable() {
    RuntimeException wrapped =
        new RuntimeException(new SQLTransientConnectionException("Acquisition timeout while waiting for connection"));

    assertEquals(Status.Code.UNAVAILABLE, GrpcErrors.toStatus(wrapped).getCode());
  }

  @Test
  void otherErrorsAreInternalWithoutDetails() {
    Status status = GrpcErrors.toStatus(new IllegalStateException("select * from tenant_avto.items failed"));

    assertEquals(Status.Code.INTERNAL, status.getCode());
    assertEquals("Internal error.", status.getDescription());
  }

  @Test
  void otherSqlErrorsAreInternal() {
    assertEquals(
        Status.Code.INTERNAL,
        GrpcErrors.toStatus(new SQLException("duplicate key", "23505")).getCode());
  }
}
