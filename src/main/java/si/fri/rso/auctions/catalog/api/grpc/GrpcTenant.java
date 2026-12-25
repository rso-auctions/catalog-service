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

  /** Metadata header with the id of the HTTP request that led to the call; optional, only for the logs. */
  static final Metadata.Key<String> REQUEST_ID_HEADER =
      Metadata.Key.of("x-request-id", Metadata.ASCII_STRING_MARSHALLER);

  /** Request id of the current call, or {@code null}. */
  static final Context.Key<String> REQUEST_ID = Context.key("rso-request-id");

  private GrpcTenant() {}
}
