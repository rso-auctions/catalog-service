package si.fri.rso.auctions.catalog.api.graphql;

import io.quarkus.security.identity.SecurityIdentity;
import io.vertx.core.http.HttpServerRequest;
import jakarta.annotation.Priority;
import jakarta.interceptor.AroundInvoke;
import jakarta.interceptor.Interceptor;
import jakarta.interceptor.InvocationContext;
import si.fri.rso.auctions.catalog.security.TenantClaimFilter;
import si.fri.rso.auctions.catalog.tenancy.TenantContext;
import si.fri.rso.auctions.catalog.tenancy.TenantRegistry;
import si.fri.rso.auctions.catalog.tenancy.TenantRequestFilter;

/** Implements {@link GraphQlTenant}. Failures become GraphQL errors with the same codes as the REST responses. */
@GraphQlTenant
@Interceptor
@Priority(Interceptor.Priority.APPLICATION)
public class GraphQlTenantInterceptor {

  private final HttpServerRequest request;
  private final TenantRegistry tenantRegistry;
  private final TenantContext tenantContext;
  private final SecurityIdentity identity;

  public GraphQlTenantInterceptor(
      HttpServerRequest request,
      TenantRegistry tenantRegistry,
      TenantContext tenantContext,
      SecurityIdentity identity) {
    this.request = request;
    this.tenantRegistry = tenantRegistry;
    this.tenantContext = tenantContext;
    this.identity = identity;
  }

  @AroundInvoke
  Object inTenant(InvocationContext invocation) throws Exception {
    String tenantId = request.getHeader(TenantRequestFilter.TENANT_HEADER);
    if (tenantId == null || tenantId.isBlank()) {
      throw new GraphQlTenantException.Missing();
    }
    if (!tenantRegistry.isKnown(tenantId)) {
      throw new GraphQlTenantException.Unknown();
    }
    if (!TenantClaimFilter.mayActIn(identity, tenantId)) {
      throw new GraphQlTenantException.Mismatch();
    }
    tenantContext.setTenantId(tenantId);
    return invocation.proceed();
  }
}
