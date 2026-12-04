package si.fri.rso.auctions.catalog.api.grpc;

import io.grpc.Context;
import io.grpc.Metadata;

/** How the tenant travels in gRPC calls: the {@code x-tenant-id} metadata header, like X-Tenant-Id over HTTP. */
public final class GrpcTenant {

  /** Metadata header with the tenant id. */
  public static final Metadata.Key<String> HEADER =
      Metadata.Key.of("x-tenant-id", Metadata.ASCII_STRING_MARSHALLER);

  /** Tenant of the current call, set by {@link TenantGrpcInterceptor} after it validated the header. */
  static final Context.Key<String> CURRENT = Context.key("rso-tenant-id");

  private GrpcTenant() {}
}
