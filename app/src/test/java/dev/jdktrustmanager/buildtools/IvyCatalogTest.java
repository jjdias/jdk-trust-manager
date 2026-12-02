package dev.jdktrustmanager.buildtools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.jdktrustmanager.persist.JsonStores;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class IvyCatalogTest {

    private static final String LISTING = """
            <html><body><pre>
            <a href="2.4.0/">2.4.0/</a>
            <a href="2.5.2/">2.5.2/</a>
            <a href="2.5.0-rc1/">2.5.0-rc1/</a>
            <a href="2.5.3/">2.5.3/</a>
            </pre></body></html>
            """;

    @TempDir
    Path directory;

    private final AtomicInteger calls = new AtomicInteger();
    private boolean failing;
    private boolean empty;

    private final ToolHttp http = url -> {
        calls.incrementAndGet();
        if (failing) {
            throw new IOException("offline");
        }
        if (empty) {
            return "<html><body>Please try again later</body></html>".getBytes(StandardCharsets.UTF_8);
        }
        return LISTING.getBytes(StandardCharsets.UTF_8);
    };

    private IvyCatalog catalogAt(Instant now) {
        return new IvyCatalog(http, new JsonStores(), directory.resolve("ivy-versions.json"), Clock.fixed(now, ZoneOffset.UTC));
    }

    @Test
    void freshFetchIsSortedNewestFirst() throws Exception {
        var load = catalogAt(Instant.parse("2026-11-27T10:00:00Z")).versions(24, false);

        assertFalse(load.stale());
        assertEquals(List.of("2.5.3", "2.5.2", "2.5.0-rc1", "2.4.0"), load.value());
    }

    @Test
    void freshCacheMakesNoRequest() throws Exception {
        Instant start = Instant.parse("2026-11-27T10:00:00Z");
        catalogAt(start).versions(24, false);
        calls.set(0);

        var load = catalogAt(start.plus(Duration.ofHours(1))).versions(24, false);

        assertEquals(0, calls.get());
        assertFalse(load.stale());
        assertEquals("2.5.3", load.value().get(0));
    }

    @Test
    void expiredCacheRefetchesOnce() throws Exception {
        Instant start = Instant.parse("2026-11-27T10:00:00Z");
        catalogAt(start).versions(24, false);
        calls.set(0);

        catalogAt(start.plus(Duration.ofHours(25))).versions(24, false);

        assertEquals(1, calls.get());
    }

    @Test
    void offlineWithACacheReturnsItMarkedStale() throws Exception {
        Instant start = Instant.parse("2026-11-27T10:00:00Z");
        catalogAt(start).versions(24, false);
        failing = true;

        var load = catalogAt(start.plus(Duration.ofHours(30))).versions(24, false);

        assertTrue(load.stale());
        assertTrue(load.value().contains("2.4.0"));
    }

    @Test
    void offlineWithoutACacheThrows() {
        failing = true;

        assertThrows(IOException.class, () -> catalogAt(Instant.now()).versions(24, false));
    }

    @Test
    void aDamagedCacheIsTreatedAsEmpty() throws Exception {
        Files.writeString(directory.resolve("ivy-versions.json"), "{not json");

        var load = catalogAt(Instant.parse("2026-11-27T10:00:00Z")).versions(24, false);

        assertEquals("2.5.3", load.value().get(0));
    }

    @Test
    void anEmptyParseKeepsTheGoodCacheAndServesItStale() throws Exception {
        Instant start = Instant.parse("2026-11-27T10:00:00Z");
        catalogAt(start).versions(24, false);
        Path cache = directory.resolve("ivy-versions.json");
        String before = Files.readString(cache);
        empty = true;

        var load = catalogAt(start.plus(Duration.ofHours(30))).versions(24, false);

        assertTrue(load.stale());
        assertEquals("2.5.3", load.value().get(0));
        assertEquals(before, Files.readString(cache));
    }

    @Test
    void anEmptyParseWithoutACacheThrowsAndWritesNothing() {
        empty = true;

        assertThrows(IOException.class, () -> catalogAt(Instant.now()).versions(24, false));
        assertFalse(Files.exists(directory.resolve("ivy-versions.json")));
    }
}
