package si.fri.rso.auctions.catalog.api.graphql;

import jakarta.interceptor.InterceptorBinding;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Runs GraphQL operations in the tenant of the request, with the checks {@code TenantRequestFilter} and {@code
 * TenantClaimFilter} make for REST: the GraphQL endpoint is no JAX-RS resource, so those filters do not run for it.
 */
@InterceptorBinding
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
public @interface GraphQlTenant {}
