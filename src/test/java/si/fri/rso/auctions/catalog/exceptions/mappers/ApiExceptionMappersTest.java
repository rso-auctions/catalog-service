package si.fri.rso.auctions.catalog.exceptions.mappers;

import static org.junit.jupiter.api.Assertions.assertEquals;

import jakarta.persistence.OptimisticLockException;
import org.junit.jupiter.api.Test;

/** Mappings that a REST test cannot provoke reliably. */
class ApiExceptionMappersTest {

  /** Hibernate's own version check, for a change made by another request between load and write. */
  @Test
  void hibernateVersionConflictIsVersionConflict() {
    var response = new ApiExceptionMappers().versionConflict(new OptimisticLockException());
    assertEquals(409, response.getStatus());
    assertEquals("VERSION_CONFLICT", response.getEntity().code());
  }
}
