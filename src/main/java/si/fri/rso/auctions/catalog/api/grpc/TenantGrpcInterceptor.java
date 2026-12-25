package si.fri.rso.auctions.catalog.api.grpc;

import io.grpc.Context;
import io.grpc.Contexts;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;
import jakarta.enterprise.context.ApplicationScoped;
import si.fri.rso.auctions.catalog.logging.LogContext;
import si.fri.rso.auctions.catalog.tenancy.TenantRegistry;

/**
 * The gRPC counterpart of {@code TenantRequestFilter}: rejects a call without a known tenant in {@code x-tenant-id}
 * with INVALID_ARGUMENT and otherwise puts the tenant into the call's {@link Context}. Registered on the tenant
 * services only, not globally, so the standard gRPC health service keeps working without a tenant.
 */
@ApplicationScoped
public class TenantGrpcInterceptor implements ServerInterceptor {

  private final TenantRegistry tenantRegistry;

  public TenantGrpcInterceptor(TenantRegistry tenantRegistry) {
    this.tenantRegistry = tenantRegistry;
  }

  @Override
  public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(
      ServerCall<ReqT, RespT> call, Metadata headers, ServerCallHandler<ReqT, RespT> next) {
    String tenantId = headers.get(GrpcTenant.HEADER);
    if (tenantId == null || tenantId.isBlank()) {
      return reject(call, "Metadata x-tenant-id is required.");
    }
    if (!tenantRegistry.isKnown(tenantId)) {
      // The value is not echoed back: it is client input of arbitrary length.
      return reject(call, "Unknown tenant in x-tenant-id.");
    }
    String requestId = headers.get(GrpcTenant.REQUEST_ID_HEADER);
    Context context =
        Context.current()
            .withValue(GrpcTenant.CURRENT, tenantId)
            .withValue(GrpcTenant.REQUEST_ID, LogContext.isValidRequestId(requestId) ? requestId : null);
    return Contexts.interceptCall(context, call, headers, next);
  }

  private static <ReqT, RespT> ServerCall.Listener<ReqT> reject(ServerCall<ReqT, RespT> call, String message) {
    call.close(Status.INVALID_ARGUMENT.withDescription(message), new Metadata());
    return new ServerCall.Listener<>() {};
  }
}
