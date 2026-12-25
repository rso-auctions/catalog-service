package si.fri.rso.auctions.catalog.exceptions.mappers;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import io.quarkus.hibernate.validator.runtime.jaxrs.ResteasyReactiveViolationException;
import jakarta.persistence.OptimisticLockException;
import jakarta.validation.ConstraintViolation;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.NotSupportedException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.stream.Collectors;
import org.jboss.logging.Logger;
import org.jboss.resteasy.reactive.RestResponse;
import org.jboss.resteasy.reactive.server.ServerExceptionMapper;
import si.fri.rso.auctions.catalog.exceptions.BlankRejectionReasonException;
import si.fri.rso.auctions.catalog.exceptions.InvalidItemTransitionException;
import si.fri.rso.auctions.catalog.exceptions.InvalidPhotoException;
import si.fri.rso.auctions.catalog.exceptions.ItemNotEditableException;
import si.fri.rso.auctions.catalog.exceptions.ItemNotFoundException;
import si.fri.rso.auctions.catalog.exceptions.ItemVersionConflictException;
import si.fri.rso.auctions.catalog.exceptions.NotItemOwnerException;
import si.fri.rso.auctions.catalog.exceptions.PhotoStorageException;
import si.fri.rso.auctions.catalog.exceptions.OwnItemReviewException;
import si.fri.rso.auctions.catalog.exceptions.PhotosBusyException;
import si.fri.rso.auctions.catalog.exceptions.UnknownCategoryException;
import si.fri.rso.auctions.catalog.lib.dto.ErrorResponse;

/**
 * Turns domain and validation exceptions into REST responses with an {@link ErrorResponse} body. The codes are part of
 * the API: clients branch on them, so they do not change.
 */
public class ApiExceptionMappers {

  private static final Logger LOG = Logger.getLogger(ApiExceptionMappers.class);

  @ServerExceptionMapper
  public RestResponse<ErrorResponse> itemNotFound(ItemNotFoundException e) {
    return error(RestResponse.Status.NOT_FOUND, "ITEM_NOT_FOUND", "Item not found.");
  }

  @ServerExceptionMapper
  public RestResponse<ErrorResponse> notOwner(NotItemOwnerException e) {
    return error(RestResponse.Status.FORBIDDEN, "NOT_ITEM_OWNER", e.getMessage());
  }

  @ServerExceptionMapper
  public RestResponse<ErrorResponse> notEditable(ItemNotEditableException e) {
    return error(RestResponse.Status.CONFLICT, "ITEM_NOT_EDITABLE", e.getMessage());
  }

  @ServerExceptionMapper
  public RestResponse<ErrorResponse> invalidTransition(InvalidItemTransitionException e) {
    return error(RestResponse.Status.CONFLICT, "INVALID_STATUS_TRANSITION", e.getMessage());
  }

  @ServerExceptionMapper
  public RestResponse<ErrorResponse> blankReason(BlankRejectionReasonException e) {
    return error(RestResponse.Status.BAD_REQUEST, "VALIDATION_FAILED", e.getMessage());
  }

  @ServerExceptionMapper
  public RestResponse<ErrorResponse> ownItem(OwnItemReviewException e) {
    return error(RestResponse.Status.FORBIDDEN, "OWN_ITEM", e.getMessage());
  }

  /** Both the explicit version check and Hibernate's own, for a change made by another request meanwhile. */
  @ServerExceptionMapper({ItemVersionConflictException.class, OptimisticLockException.class})
  public RestResponse<ErrorResponse> versionConflict(RuntimeException e) {
    return error(
        RestResponse.Status.CONFLICT, "VERSION_CONFLICT", "The data was changed in the meantime; load it again.");
  }

  @ServerExceptionMapper
  public RestResponse<ErrorResponse> unknownCategory(UnknownCategoryException e) {
    return error(RestResponse.Status.BAD_REQUEST, "UNKNOWN_CATEGORY", e.getMessage());
  }

  @ServerExceptionMapper
  public RestResponse<ErrorResponse> invalidPhoto(InvalidPhotoException e) {
    return error(RestResponse.Status.BAD_REQUEST, "INVALID_PHOTO", e.getMessage());
  }

  /** Logged here, once per request: clients learn only that photos do not work right now. */
  @ServerExceptionMapper
  public RestResponse<ErrorResponse> photoStorage(PhotoStorageException e) {
    LOG.errorf(e, "Photos are unavailable");
    return error(
        RestResponse.Status.SERVICE_UNAVAILABLE,
        "PHOTOS_UNAVAILABLE",
        "Photos cannot be stored or read right now. Try again in a minute.");
  }

  @ServerExceptionMapper
  public RestResponse<ErrorResponse> photosBusy(PhotosBusyException e) {
    return RestResponse.ResponseBuilder.create(
            RestResponse.Status.SERVICE_UNAVAILABLE, new ErrorResponse("PHOTOS_BUSY", e.getMessage()))
        .type(MediaType.APPLICATION_JSON_TYPE)
        .header(HttpHeaders.RETRY_AFTER, 2)
        .build();
  }

  /**
   * Invalid request bodies or parameters (Bean Validation on the resource methods). Only violations of the request:
   * a violation found when an entity is written is a server error and stays a 500.
   */
  @ServerExceptionMapper
  public RestResponse<ErrorResponse> invalid(ResteasyReactiveViolationException e) {
    String message =
        e.getConstraintViolations().stream()
            .map(ApiExceptionMappers::describe)
            .sorted()
            .collect(Collectors.joining("; "));
    return error(RestResponse.Status.BAD_REQUEST, "VALIDATION_FAILED", message);
  }

  /**
   * A body that is no JSON, or JSON of the wrong shape (a string where a number belongs, a malformed UUID). The
   * message does not repeat the client's input. MismatchedInputException is named because Quarkus has its own
   * mapper for it, which would win over the more general one and echo the input.
   */
  @ServerExceptionMapper({JsonProcessingException.class, MismatchedInputException.class})
  public RestResponse<ErrorResponse> malformed(JsonProcessingException e) {
    return error(
        RestResponse.Status.BAD_REQUEST,
        "MALFORMED_REQUEST",
        "The request body is not valid JSON of the expected shape.");
  }

  /**
   * The JSON reader reports a body that is no JSON at all wrapped in a 400; other web exceptions keep their own
   * response.
   */
  @ServerExceptionMapper
  public Response webApplication(WebApplicationException e) {
    if (e.getResponse().getStatus() == 400 && e.getCause() instanceof JsonProcessingException cause) {
      return malformed(cause).toResponse();
    }
    return e.getResponse();
  }

  /** Unknown paths, and path parameters of the wrong type (an id that is no UUID). */
  @ServerExceptionMapper
  public RestResponse<ErrorResponse> notFound(NotFoundException e) {
    return error(RestResponse.Status.NOT_FOUND, "NOT_FOUND", "Not found.");
  }

  @ServerExceptionMapper
  public RestResponse<ErrorResponse> unsupportedMediaType(NotSupportedException e) {
    return error(RestResponse.Status.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE", "This endpoint does not accept the body's Content-Type.");
  }

  /** "title: must not be blank", without the method and parameter names of the path. */
  private static String describe(ConstraintViolation<?> violation) {
    String path = violation.getPropertyPath().toString();
    String field = path.substring(path.lastIndexOf('.') + 1);
    return field + ": " + violation.getMessage();
  }

  private static RestResponse<ErrorResponse> error(RestResponse.Status status, String code, String message) {
    return RestResponse.status(status, new ErrorResponse(code, message));
  }
}
