package dev.jdktrustmanager.buildtools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.jdktrustmanager.buildtools.IvyInstaller.IvyJar;
import dev.jdktrustmanager.model.Tool;
import dev.jdktrustmanager.model.ToolInstallation;
import dev.jdktrustmanager.model.ToolSource;
import dev.jdktrustmanager.model.Verification;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

class IvyInstallerTest {

    @TempDir
    Path directory;

    private Path root;
    private Path antHome;
    private Path lib;
    private Path source;
    private final Map<String, byte[]> served = new HashMap<>();
    private final AtomicInteger downloads = new AtomicInteger();
    private final ToolHttp http = url -> {
        byte[] body = served.get(url);
        if (body == null) {
            throw new NotFoundException(url);
        }
        return body;
    };

    @BeforeEach
    void setUp() throws IOException {
        root = directory.resolve("Java");
        antHome = root.resolve("build-tools").resolve("ant-1.10.15");
        lib = antHome.resolve("lib");
        Files.createDirectories(lib);
        source = directory.resolve("download.zip");
    }

    private ToolInstallation ant(Path home, boolean pinned) {
        return new ToolInstallation(Tool.ANT, "1.10.15", home.toString(), ToolSource.DOWNLOADED, Verification.SIGNATURE,
                Instant.now(), false, pinned, "");
    }

    /** A zip like Ivy's: one top folder with the jar inside; {@code antlib} false leaves the antlib entry out. */
    private void ivyZip(String version, boolean antlib) throws IOException {
        String top = "apache-ivy-" + version;
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(source))) {
            out.putNextEntry(new ZipEntry(top + "/ivy-" + version + ".jar"));
            out.write(jarBytes(antlib));
            out.closeEntry();
            out.putNextEntry(new ZipEntry(top + "/README"));
            out.write("ivy".getBytes(StandardCharsets.US_ASCII));
            out.closeEntry();
        }
        served.put(Ivy.INSTANCE.zipUrl(version) + ".sha512", Checksums.hex(source, Verification.SHA512).getBytes(StandardCharsets.US_ASCII));
    }

    private static byte[] jarBytes(boolean antlib) throws IOException {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try (ZipOutputStream jar = new ZipOutputStream(bytes)) {
            jar.putNextEntry(new ZipEntry(antlib ? IvyInstaller.ANTLIB : "org/apache/ivy/Other.class"));
            jar.write(new byte[] {1});
            jar.closeEntry();
        }
        return bytes.toByteArray();
    }

    private IvyInstaller installer() {
        return installer(null);
    }

    private IvyInstaller installer(IvyInstaller.Mover mover) {
        ToolInstaller.Downloader downloader = (url, target, progress) -> {
            downloads.incrementAndGet();
            Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
        };
        ToolVerifier verifier = new ToolVerifier(http, directory.resolve("keys"));
        Path cache = directory.resolve("cache");
        return mover == null ? new IvyInstaller(downloader, verifier, cache)
                : new IvyInstaller(downloader, verifier, cache, mover);
    }

    private void write(Path file, String content) throws IOException {
        Files.write(file, content.getBytes(StandardCharsets.US_ASCII));
    }

    private void jarWithManifest(Path file, String manifest) throws IOException {
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(file))) {
            out.putNextEntry(new ZipEntry("META-INF/MANIFEST.MF"));
            out.write(("Manifest-Version: 1.0\r\n" + manifest + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            out.closeEntry();
        }
    }

    private List<String> libNames() throws IOException {
        try (var children = Files.list(lib)) {
            return children.map(path -> path.getFileName().toString()).sorted().toList();
        }
    }

    @Test
    void placesTheJarInLibAndDetectReportsItsVersion() throws Exception {
        ivyZip("2.5.3", true);

        ToolVerifier.Outcome outcome = installer().install(ant(antHome, false), "2.5.3", root, null);

        assertEquals(Verification.SHA512, outcome.used());
        assertEquals(List.of("ivy-2.5.3.jar"), libNames());
        List<IvyJar> found = IvyInstaller.detect(antHome);
        assertEquals(1, found.size());
        assertEquals("2.5.3", found.get(0).versionOrNull());
        try (var leftovers = Files.list(root.resolve("build-tools"))) {
            assertTrue(leftovers.noneMatch(path -> path.getFileName().toString().startsWith(".unpack-")));
        }
    }

    @Test
    void aJarWithoutAntlibThrowsAndLibIsUnchanged() throws Exception {
        write(lib.resolve("ant.jar"), "x");
        ivyZip("2.5.3", false);

        IOException error = assertThrows(IOException.class, () -> installer().install(ant(antHome, false), "2.5.3", root, null));

        assertTrue(error.getMessage().contains("antlib.xml"));
        assertEquals(List.of("ant.jar"), libNames());
    }

    @Test
    void anOldJarIsRemovedOnlyAfterTheNewOneIsIn() throws Exception {
        write(lib.resolve("ivy-2.4.0.jar"), "old");
        write(lib.resolve("ant.jar"), "x");
        ivyZip("2.5.3", true);

        installer().install(ant(antHome, false), "2.5.3", root, null);

        assertEquals(List.of("ant.jar", "ivy-2.5.3.jar"), libNames());
    }

    @Test
    void aFailureAtTheMoveLeavesTheOldJarAndNoPartFile() throws Exception {
        write(lib.resolve("ivy-2.4.0.jar"), "old");
        ivyZip("2.5.3", true);
        IvyInstaller failing = installer((from, to) -> {
            throw new IOException("disk full");
        });

        assertThrows(IOException.class, () -> failing.install(ant(antHome, false), "2.5.3", root, null));

        assertEquals(List.of("ivy-2.4.0.jar"), libNames());
        assertEquals("old", Files.readString(lib.resolve("ivy-2.4.0.jar")));
    }

    @Test
    void theSameVersionIsRefusedBeforeAnyDownload() throws Exception {
        write(lib.resolve("ivy-2.5.3.jar"), "same");
        ivyZip("2.5.3", true);

        IOException error = assertThrows(IOException.class, () -> installer().install(ant(antHome, false), "2.5.3", root, null));

        assertEquals("Ivy 2.5.3 is already in Ant 1.10.15", error.getMessage());
        assertEquals(0, downloads.get());
    }

    @Test
    void aPinnedAntIsRefusedBeforeAnyDownload() throws Exception {
        ivyZip("2.5.3", true);

        IOException error = assertThrows(IOException.class, () -> installer().install(ant(antHome, true), "2.5.3", root, null));

        assertEquals("Ant 1.10.15 is pinned. Unpin it first.", error.getMessage());
        assertEquals(0, downloads.get());
    }

    @Test
    void anAntOutsideBuildToolsIsRefusedBeforeAnyDownload() throws Exception {
        Path outside = directory.resolve("elsewhere").resolve("ant-1.10.15");
        Files.createDirectories(outside.resolve("lib"));
        ivyZip("2.5.3", true);

        assertThrows(IOException.class, () -> installer().install(ant(outside, false), "2.5.3", root, null));
        assertThrows(IOException.class, () -> installer().remove(ant(outside, false), root));

        assertEquals(0, downloads.get());
    }

    @Test
    void detectIgnoresOtherJarsAndSourcesJars() throws Exception {
        write(lib.resolve("ant-apache-bsf.jar"), "x");
        write(lib.resolve("ivy-2.5.3-sources.jar"), "x");
        write(lib.resolve("ivy-2.5.3-javadoc.jar"), "x");
        write(lib.resolve("ivy-2.5.3.jar"), "x");
        write(lib.resolve("IVY-2.4.0.JAR"), "x");

        List<IvyJar> found = IvyInstaller.detect(antHome);

        assertEquals(List.of("2.4.0", "2.5.3"), found.stream().map(IvyJar::versionOrNull).toList());
    }

    @Test
    void detectReadsTheManifestWhenTheNameHasNoVersion() throws Exception {
        jarWithManifest(lib.resolve("ivy.jar"), "Implementation-Version: 2.4.0");

        assertEquals("2.4.0", IvyInstaller.detect(antHome).get(0).versionOrNull());
    }

    @Test
    void detectFallsBackToBundleVersionThenNull() throws Exception {
        jarWithManifest(lib.resolve("ivy.jar"), "Bundle-Version: 2.3.0");
        assertEquals("2.3.0", IvyInstaller.detect(antHome).get(0).versionOrNull());

        jarWithManifest(lib.resolve("ivy.jar"), "Created-By: test");
        assertEquals(null, IvyInstaller.detect(antHome).get(0).versionOrNull());
    }

    @Test
    void removeDeletesEveryDetectedIvyJar() throws Exception {
        write(lib.resolve("ivy-2.4.0.jar"), "a");
        write(lib.resolve("ivy.jar"), "b");
        write(lib.resolve("ant-apache-bsf.jar"), "c");

        installer().remove(ant(antHome, false), root);

        assertEquals(List.of("ant-apache-bsf.jar"), libNames());
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void aJarHeldOpenMakesRemoveFailNamingTheFile() throws Exception {
        ivyZip("2.5.3", true);
        installer().install(ant(antHome, false), "2.5.3", root, null);
        Path jar = lib.resolve("ivy-2.5.3.jar");

        try (JarFile held = new JarFile(jar.toFile())) {
            IOException error = assertThrows(IOException.class, () -> installer().remove(ant(antHome, false), root));

            assertTrue(error.getMessage().contains("ivy-2.5.3.jar"));
            assertTrue(Files.exists(jar));
            assertFalse(held.stream().findAny().isEmpty());
        }
    }

    @Test
    void removeOthersKeepsThePickedVersionAndDeletesTheRest() throws Exception {
        write(lib.resolve("ivy-2.4.0.jar"), "a");
        write(lib.resolve("ivy-2.5.3.jar"), "b");
        write(lib.resolve("ivy.jar"), "c");
        write(lib.resolve("ant.jar"), "d");

        installer().removeOthers(ant(antHome, false), "2.5.3", root);

        assertEquals(List.of("ant.jar", "ivy-2.5.3.jar"), libNames());
    }

    @Test
    void removeOthersRefusesPinnedAndOutsideBuildTools() throws Exception {
        write(lib.resolve("ivy-2.4.0.jar"), "a");
        write(lib.resolve("ivy-2.5.3.jar"), "b");
        Path outside = directory.resolve("elsewhere").resolve("ant-1.10.15");
        Files.createDirectories(outside.resolve("lib"));
        write(outside.resolve("lib").resolve("ivy-2.4.0.jar"), "a");

        IOException pinned = assertThrows(IOException.class, () -> installer().removeOthers(ant(antHome, true), "2.5.3", root));
        assertEquals("Ant 1.10.15 is pinned. Unpin it first.", pinned.getMessage());
        assertThrows(IOException.class, () -> installer().removeOthers(ant(outside, false), "2.5.3", root));

        assertEquals(List.of("ivy-2.4.0.jar", "ivy-2.5.3.jar"), libNames());
        assertTrue(Files.exists(outside.resolve("lib").resolve("ivy-2.4.0.jar")));
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void aLockedOldJarFailsTheReplaceWithAHintAndLeavesTheNewJar() throws Exception {
        write(lib.resolve("ivy-2.4.0.jar"), "old");
        ivyZip("2.5.3", true);

        try (java.io.RandomAccessFile held = new java.io.RandomAccessFile(lib.resolve("ivy-2.4.0.jar").toFile(), "r")) {
            IOException error = assertThrows(IOException.class, () -> installer().install(ant(antHome, false), "2.5.3", root, null));

            assertTrue(error.getMessage().contains("ivy-2.4.0.jar"));
            assertTrue(error.getMessage().contains("Close any running builds that use this Ant, then choose Install Ivy again to finish."));
            assertTrue(Files.exists(lib.resolve("ivy-2.5.3.jar")));
            assertTrue(held.length() > 0);
        }
    }
}
