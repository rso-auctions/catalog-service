package si.fri.rso.auctions.catalog.api.graphql;

import io.smallrye.graphql.api.ErrorCode;
import si.fri.rso.auctions.catalog.tenancy.TenantRequestFilter;

/**
 * Tenant failures of a GraphQL request, with the codes of the REST API in {@code extensions.code}. Runtime
 * exceptions, as an interceptor cannot throw checked exceptions that the methods do not declare; their messages reach
 * the client because application.properties lists them in {@code show-runtime-exception-message}.
 */
public abstract class GraphQlTenantException extends RuntimeException {

  protected GraphQlTenantException(String message) {
    super(message);
  }

  @ErrorCode("TENANT_MISSING")
  public static class Missing extends GraphQlTenantException {
    public Missing() {
      super("Header " + TenantRequestFilter.TENANT_HEADER + " is required.");
    }
  }

  @ErrorCode("TENANT_UNKNOWN")
  public static class Unknown extends GraphQlTenantException {
    public Unknown() {
      super("Unknown tenant in " + TenantRequestFilter.TENANT_HEADER + ".");
    }
  }

  @ErrorCode("TENANT_MISMATCH")
  public static class Mismatch extends GraphQlTenantException {
    public Mismatch() {
      super("The user does not belong to this tenant.");
    }
  }
}
