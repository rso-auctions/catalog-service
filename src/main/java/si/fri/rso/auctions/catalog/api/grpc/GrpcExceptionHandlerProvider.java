package si.fri.rso.auctions.catalog.api.grpc;

import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.quarkus.grpc.ExceptionHandler;
import io.quarkus.grpc.ExceptionHandlerProvider;
import jakarta.enterprise.context.ApplicationScoped;

/**
 * Replaces Quarkus' default gRPC exception handling, which puts the exception class name and message into the status
 * description. Applies to every gRPC service of this application; the mapping is in {@link GrpcErrors}.
 */
@ApplicationScoped
public class GrpcExceptionHandlerProvider implements ExceptionHandlerProvider {

  @Override
  public <ReqT, RespT> ExceptionHandler<ReqT, RespT> createHandler(
      ServerCall.Listener<ReqT> listener, ServerCall<ReqT, RespT> call, Metadata metadata) {
    return new ExceptionHandler<>(listener, call, metadata) {
      @Override
      protected void handleException(Throwable failure, ServerCall<ReqT, RespT> serverCall, Metadata trailers) {
        serverCall.close(GrpcErrors.toStatus(failure), trailers);
      }
    };
  }

  /** Used for failures of Mutiny handlers (a failed {@code Uni}). */
  @Override
  public Throwable transform(Throwable failure) {
    return GrpcErrors.toStatusException(failure);
  }
}
