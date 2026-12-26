package si.fri.rso.auctions.catalog.photocheck;

import io.quarkus.rest.client.reactive.QuarkusRestClientBuilder;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.WebApplicationException;
import java.net.URI;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.faulttolerance.Retry;
import si.fri.rso.auctions.catalog.lib.dto.PhotoConcern;

/** Asks Azure AI Content Safety what is in a photo. */
@ApplicationScoped
public class ContentSafetyClient {

  private static final String API_VERSION = "2024-09-01";

  @ConfigProperty(name = "rso.photo-check.endpoint")
  Optional<URI> endpoint;

  @ConfigProperty(name = "rso.photo-check.key")
  Optional<String> key;

  @ConfigProperty(name = "rso.photo-check.min-severity")
  int minSeverity;

  @ConfigProperty(name = "rso.photo-check.timeout-ms")
  long timeoutMs;

  private ContentSafetyApi api;

  @PostConstruct
  void connect() {
    if (isConfigured()) {
      api =
          QuarkusRestClientBuilder.newBuilder()
              .baseUri(endpoint.orElseThrow())
              .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
              .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
              .build(ContentSafetyApi.class);
    }
  }

  /** Without an address and a key the service runs as usual, only photos stay unchecked. */
  public boolean isConfigured() {
    return endpoint.isPresent() && key.isPresent();
  }

  /**
   * What the photo contains, from the configured severity up. Three tries at most; the free tier takes only a few
   * requests per second, so the pause before another one is a whole second.
   *
   * @throws ContentSafetyException if there is no usable answer
   */
  @Retry(maxRetries = 2, delay = 1000, jitter = 300, retryOn = ContentSafetyException.Temporary.class)
  public Set<PhotoConcern> concerns(byte[] photo) {
    ContentSafetyApi.ImageAnalysis answer = analyze(photo);
    List<ContentSafetyApi.CategoryAnalysis> found = answer == null ? null : answer.categoriesAnalysis();
    if (found == null || found.isEmpty() || found.contains(null)) {
      // Not the same as an answer that says 0 for every category.
      throw new ContentSafetyException("Content Safety answered without categories", null);
    }
    Set<PhotoConcern> concerns = EnumSet.noneOf(PhotoConcern.class);
    for (var category : found) {
      if (category.severity() != null && category.severity() >= minSeverity) {
        concerns.add(concern(category.category()));
      }
    }
    return concerns;
  }

  private ContentSafetyApi.ImageAnalysis analyze(byte[] photo) {
    try {
      return api.analyze(
          API_VERSION, key.orElseThrow(), new ContentSafetyApi.ImageRequest(new ContentSafetyApi.Image(photo)));
    } catch (WebApplicationException e) {
      int status = e.getResponse().getStatus();
      String message = "Content Safety answered " + status;
      throw status == 429 || status >= 500
          ? new ContentSafetyException.Temporary(message, e)
          : new ContentSafetyException(message, e);
    } catch (ProcessingException e) {
      throw new ContentSafetyException.Temporary("Content Safety does not answer", e);
    }
  }

  private static PhotoConcern concern(String category) {
    return switch (category) {
      case "Hate" -> PhotoConcern.HATE;
      case "SelfHarm" -> PhotoConcern.SELF_HARM;
      case "Sexual" -> PhotoConcern.SEXUAL;
      case "Violence" -> PhotoConcern.VIOLENCE;
      case null, default -> PhotoConcern.OTHER;
    };
  }
}
