package si.fri.rso.auctions.catalog.support;

import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;
import java.util.Map;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;

/** Azurite, Microsoft's emulator of Blob Storage, for every {@code @QuarkusTest}. */
@QuarkusTestResource(value = AzuriteTestResource.class, restrictToAnnotatedClass = false)
public class AzuriteTestResource implements QuarkusTestResourceLifecycleManager {

  /** Azurite's fixed account, the same in every installation and published in its documentation. */
  private static final String ACCOUNT =
      "DefaultEndpointsProtocol=http;AccountName=devstoreaccount1;AccountKey="
          + "Eby8vdM02xNOcqFlqUwJPLlmEtlCDXJ1OUzFT50uSRZ6IFsuFq2UVErCz4I6tq/K1SZFPTOtr/KBHBeksoGMGw==;";

  private GenericContainer<?> azurite;

  @Override
  public Map<String, String> start() {
    azurite =
        new GenericContainer<>("mcr.microsoft.com/azure-storage/azurite:3.38.0")
            .withCommand("azurite-blob", "--blobHost", "0.0.0.0", "--skipApiVersionCheck")
            .withExposedPorts(10000)
            .waitingFor(Wait.forLogMessage(".*successfully listen.*", 1));
    azurite.start();
    return Map.of(
        "rso.photos.connection-string",
        ACCOUNT
            + "BlobEndpoint=http://"
            + azurite.getHost()
            + ":"
            + azurite.getMappedPort(10000)
            + "/devstoreaccount1;");
  }

  @Override
  public void stop() {
    if (azurite != null) {
      azurite.stop();
    }
  }
}
