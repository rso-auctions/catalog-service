package si.fri.rso.auctions.catalog.api.grpc;

import static org.junit.jupiter.api.Assertions.assertEquals;

import grpc.health.v1.HealthOuterClass.HealthCheckRequest;
import grpc.health.v1.HealthOuterClass.HealthCheckResponse.ServingStatus;
import grpc.health.v1.MutinyHealthGrpc.MutinyHealthStub;
import io.quarkus.grpc.GrpcClient;
import io.quarkus.test.junit.QuarkusTest;
import java.time.Duration;
import org.junit.jupiter.api.Test;

/** The tenant interceptor must not apply to the standard health service: clients check it without a tenant. */
@QuarkusTest
class GrpcHealthTest {

  @GrpcClient("health")
  MutinyHealthStub health;

  @Test
  void healthCheckWorksWithoutTenant() {
    ServingStatus status =
        health
            .check(HealthCheckRequest.getDefaultInstance())
            .await()
            .atMost(Duration.ofSeconds(5))
            .getStatus();

    assertEquals(ServingStatus.SERVING, status);
  }
}
