package si.fri.rso.auctions.catalog.api.grpc;

import io.quarkus.grpc.api.ServerBuilderCustomizer;
import io.quarkus.grpc.runtime.config.GrpcServerConfiguration;
import io.vertx.grpc.VertxServerBuilder;
import jakarta.enterprise.context.ApplicationScoped;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Closes every client connection after {@code rso.grpc.server.max-connection-age} (gracefully: running calls get
 * {@code max-connection-age-grace} to finish). gRPC clients keep their connections open for as long as they can and
 * look up the list of catalog pods again only when one closes, so without this a client would never use pods added
 * by a scale-out. Quarkus has no property for it, hence the customizer of the separate gRPC server.
 */
@ApplicationScoped
public class GrpcConnectionAgeCustomizer implements ServerBuilderCustomizer<VertxServerBuilder> {

  private final Duration maxAge;
  private final Duration grace;

  public GrpcConnectionAgeCustomizer(
      @ConfigProperty(name = "rso.grpc.server.max-connection-age") Duration maxAge,
      @ConfigProperty(name = "rso.grpc.server.max-connection-age-grace") Duration grace) {
    this.maxAge = maxAge;
    this.grace = grace;
  }

  @Override
  public void customize(GrpcServerConfiguration config, VertxServerBuilder builder) {
    builder
        .nettyBuilder()
        .maxConnectionAge(maxAge.toMillis(), TimeUnit.MILLISECONDS)
        .maxConnectionAgeGrace(grace.toMillis(), TimeUnit.MILLISECONDS);
  }
}
