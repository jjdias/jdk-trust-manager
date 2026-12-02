package dev.jdktrustmanager.buildtools;

import dev.jdktrustmanager.catalog.DiscoCatalog;
import dev.jdktrustmanager.model.ToolVersions;
import dev.jdktrustmanager.persist.JsonStores;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** The Apache Ivy version list, cached like the tool catalog and served stale when the network is down. */
public final class IvyCatalog {

    private final ToolHttp http;
    private final JsonStores stores;
    private final Path cacheFile;
    private final Clock clock;

    public IvyCatalog(ToolHttp http, JsonStores stores, Path cacheFile) {
        this(http, stores, cacheFile, Clock.systemUTC());
    }

    IvyCatalog(ToolHttp http, JsonStores stores, Path cacheFile, Clock clock) {
        this.http = http;
        this.stores = stores;
        this.cacheFile = cacheFile;
        this.clock = clock;
    }

    /** All Ivy versions, newest first, including pre-releases. */
    public synchronized DiscoCatalog.Load<List<String>> versions(long maxAgeHours, boolean forceRefresh) throws IOException {
        IvyCatalogDocument cached = load();
        if (!forceRefresh && cached != null
                && !cached.fetchedAt().plus(Duration.ofHours(maxAgeHours)).isBefore(clock.instant())) {
            return new DiscoCatalog.Load<>(cached.versions(), false);
        }
        try {
            List<String> versions = new ArrayList<>(Ivy.versions(new String(http.get(Ivy.LIST_URL), StandardCharsets.UTF_8)));
            if (versions.isEmpty()) {
                throw new IOException("The Ivy archive listing had no versions");
            }
            versions.sort(ToolVersions.NEWEST_FIRST);
            stores.writeJson(cacheFile, new IvyCatalogDocument(clock.instant(), List.copyOf(versions)));
            return new DiscoCatalog.Load<>(List.copyOf(versions), false);
        } catch (IOException ex) {
            if (cached != null) {
                return new DiscoCatalog.Load<>(cached.versions(), true);
            }
            throw ex;
        }
    }

    private IvyCatalogDocument load() {
        if (Files.exists(cacheFile)) {
            try {
                IvyCatalogDocument document = stores.readJson(cacheFile, IvyCatalogDocument.class);
                if (document != null && document.fetchedAt() != null && document.versions() != null) {
                    return document;
                }
            } catch (IOException ex) {
                // A damaged cache is treated as empty; the next fetch rewrites it.
            }
        }
        return null;
    }
}
