package dev.jdktrustmanager.buildtools;

import java.util.List;
import java.util.Optional;

/** What the download verifier needs to know about a downloadable: where its checksums, signature, and signing keys are. */
public interface Verifiable {

    /** Checksum files to try, strongest first. Empty for Gradle, whose SHA-256 comes with the release. */
    List<Checksum> checksumUrls(String version);

    Optional<String> signatureUrl(String version);

    /** The signing keys; empty when the download is checked by a SHA-256 that comes with the release. */
    Optional<String> keysUrl();

    /** Name of the cached KEYS file, {@code <name>-KEYS.asc}; tools signed by the same keys share one. */
    String keysCacheName();
}
