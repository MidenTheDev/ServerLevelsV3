package us.to.midensthings.serverLevels.util;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import us.to.midensthings.serverLevels.ServerLevels;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.logging.Logger;

public class UpdateTracker {
    private static final String PROJECT_SLUG = "server-levels";
    private static final String VERSIONS_URL = "https://api.modrinth.com/v2/project/" + PROJECT_SLUG + "/version?loaders=%5B%22paper%22%5D";

    private final ServerLevels plugin = ServerLevels.getPlugin(ServerLevels.class);
    private final Logger logger = plugin.getLogger();
    private final String currentVersion = plugin.getPluginMeta().getVersion();

    private volatile String latestVersion;

    public void checkForUpdates() {
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        HttpRequest request = HttpRequest.newBuilder(URI.create(VERSIONS_URL))
                .header("User-Agent", "MidenTheDev/ServerLevelsV3/" + currentVersion)
                .timeout(Duration.ofSeconds(10))
                .GET()
                .build();

        // off main thread
        client.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .thenAccept(response -> {
                    if (response.statusCode() != 200) {
                        logger.warning("Update check failed: Modrinth returned HTTP " + response.statusCode());
                        return;
                    }
                    latestVersion = findLatestRelease(JsonParser.parseString(response.body()).getAsJsonArray());
                    if (latestVersion == null) return;

                    if (isNewer(latestVersion, currentVersion)) {
                        logger.warning("A new version of ServerLevels is available: " + latestVersion + " (you are running " + currentVersion + ")");
                        logger.warning("Download it at https://modrinth.com/plugin/" + PROJECT_SLUG + "/versions");
                    } else {
                        logger.info("ServerLevels is up to date");
                    }
                })
                .exceptionally(e -> {
                    logger.warning("Update check failed: " + e.getMessage());
                    return null;
                });
    }

    // Modrinth returns versions newest first, so the first release is the latest
    private String findLatestRelease(JsonArray versions) {
        for (JsonElement element : versions) {
            JsonObject version = element.getAsJsonObject();
            if (version.get("version_type").getAsString().equals("release")) {
                return version.get("version_number").getAsString();
            }
        }
        return null;
    }

    // ignore suffixes, check only numeric parts. Also used by ConfigUpdater to compare config versions
    // A pre-release (anything after a '-', like 1.2.0-Snapshot-1 or 1.2.0-RC1) is older than the release it leads up to,
    // so a server on 1.2.0-Snapshot-1 is told about 1.2.0
    static boolean isNewer(String latest, String current) {
        int latestDash = latest.indexOf('-');
        int currentDash = current.indexOf('-');
        String latestCore = latestDash < 0 ? latest : latest.substring(0, latestDash);
        String currentCore = currentDash < 0 ? current : current.substring(0, currentDash);
        int coreCompare = compareNumbers(latestCore, currentCore);
        if (coreCompare != 0) {
            return coreCompare > 0;
        }
        if (latestDash < 0 || currentDash < 0) {
            // Only the one without a suffix can be newer
            return latestDash < 0 && currentDash >= 0;
        }
        // Two pre-releases of the same version, e.g. Snapshot-1 and Snapshot-2
        return compareNumbers(latest.substring(latestDash), current.substring(currentDash)) > 0;
    }

    private static int compareNumbers(String a, String b) {
        String[] aParts = a.split("[^0-9]+");
        String[] bParts = b.split("[^0-9]+");
        int length = Math.max(aParts.length, bParts.length);
        for (int i = 0; i < length; i++) {
            int x = i < aParts.length ? parse(aParts[i]) : 0;
            int y = i < bParts.length ? parse(bParts[i]) : 0;
            if (x != y) {
                return Integer.compare(x, y);
            }
        }
        return 0;
    }

    private static int parse(String part) {
        try {
            return Integer.parseInt(part);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public boolean isUpdateAvailable() {
        return latestVersion != null && isNewer(latestVersion, currentVersion);
    }

    public String getLatestVersion() {
        return latestVersion;
    }
}
