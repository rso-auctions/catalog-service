package si.fri.rso.auctions.catalog.photocheck;

import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.QueryParam;
import java.util.List;

/**
 * The one call of <a href="https://learn.microsoft.com/rest/api/contentsafety/image-operations/analyze-image">Azure AI
 * Content Safety</a> this service uses.
 */
@Path("/contentsafety/image:analyze")
public interface ContentSafetyApi {

  @POST
  ImageAnalysis analyze(
      @QueryParam("api-version") String apiVersion,
      @HeaderParam("Ocp-Apim-Subscription-Key") String key,
      ImageRequest request);

  record ImageRequest(Image image) {}

  /** Sent as base64. At most 4 MB, 50 to 7200 pixels on each side. */
  record Image(byte[] content) {}

  record ImageAnalysis(List<CategoryAnalysis> categoriesAnalysis) {}

  /** Severity is 0 (none), 2, 4 or 6. */
  record CategoryAnalysis(String category, Integer severity) {}
}
