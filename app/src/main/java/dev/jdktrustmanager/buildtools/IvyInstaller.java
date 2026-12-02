package dev.jdktrustmanager.buildtools;

import dev.jdktrustmanager.install.ZipInstaller;
import dev.jdktrustmanager.model.ToolInstallation;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;

/** Puts Apache Ivy's jar into a managed Ant's {@code lib} folder, and takes it out again. Plain blocking code. */
public final class IvyInstaller {

    /** One Ivy jar found in an Ant's {@code lib}; the version is null when neither the name nor the manifest gives one. */
    public record IvyJar(Path path, String versionOrNull) {
    }

    /** Moves the finished copy into place. A seam so tests can fail the move. */
    @FunctionalInterface
    interface Mover {
        void move(Path from, Path to) throws IOException;
    }

    static final String ANTLIB = "org/apache/ivy/ant/antlib.xml";
    private static final Pattern NAME = Pattern.compile("(?i)ivy(-\\d[^\\\\/]*)?\\.jar");
    private static final Pattern SAFE_VERSION = Pattern.compile("[0-9A-Za-z][0-9A-Za-z.\\-]*");

    private final ToolInstaller.Downloader downloader;
    private final ToolVerifier verifier;
    private final Path zipCache;
    private final Mover mover;

    public IvyInstaller(ToolVerifier verifier, Path zipCache) {
        this((url, target, progress) -> new ZipInstaller().download(url, target, -1, progress), verifier, zipCache);
    }

    public IvyInstaller(ToolInstaller.Downloader downloader, ToolVerifier verifier, Path zipCache) {
        this(downloader, verifier, zipCache, (from, to) -> Files.move(from, to));
    }

    IvyInstaller(ToolInstaller.Downloader downloader, ToolVerifier verifier, Path zipCache, Mover mover) {
        this.downloader = downloader;
        this.verifier = verifier;
        this.zipCache = zipCache;
        this.mover = mover;
    }

    /** Ivy jars directly in {@code antHome\lib}: {@code ivy.jar} or {@code ivy-<digit>...jar}, never sources or javadoc jars. */
    public static List<IvyJar> detect(Path antHome) throws IOException {
        Path lib = antHome.resolve("lib");
        List<IvyJar> found = new ArrayList<>();
        if (!Files.isDirectory(lib)) {
            return found;
        }
        List<Path> files;
        try (var children = Files.list(lib)) {
            files = children.filter(Files::isRegularFile).sorted().toList();
        }
        for (Path file : files) {
            if (isIvyJar(file.getFileName().toString())) {
                found.add(new IvyJar(file, versionOf(file)));
            }
        }
        return found;
    }

    static boolean isIvyJar(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return NAME.matcher(name).matches() && !lower.endsWith("-sources.jar") && !lower.endsWith("-javadoc.jar");
    }

    private static String versionOf(Path jar) {
        Matcher matcher = NAME.matcher(jar.getFileName().toString());
        if (matcher.matches() && matcher.group(1) != null) {
            return matcher.group(1).substring(1);
        }
        try (JarFile file = new JarFile(jar.toFile())) {
            if (file.getManifest() != null) {
                Attributes attributes = file.getManifest().getMainAttributes();
                for (String key : List.of("Implementation-Version", "Bundle-Version")) {
                    String value = attributes.getValue(key);
                    if (value != null && !value.isBlank()) {
                        return value.strip();
                    }
                }
            }
        } catch (IOException | RuntimeException ex) {
            // Unreadable jar: its version is unknown.
        }
        return null;
    }

    public ToolVerifier.Outcome install(ToolInstallation ant, String ivyVersion, Path root,
            ZipInstaller.InstallProgress progress) throws IOException {
        if (ivyVersion == null || !SAFE_VERSION.matcher(ivyVersion).matches() || ivyVersion.contains("..")) {
            throw new IOException("Invalid Ivy version: " + ivyVersion);
        }
        Path antHome = managedHome(ant, root);
        Path lib = antHome.resolve("lib");
        if (!Files.isDirectory(lib)) {
            throw new IOException("Ant " + ant.version() + " has no lib folder: " + lib);
        }
        for (IvyJar existing : detect(antHome)) {
            if (ivyVersion.equals(existing.versionOrNull())) {
                throw new IOException("Ivy " + ivyVersion + " is already in Ant " + ant.version());
            }
        }
        String url = Ivy.INSTANCE.zipUrl(ivyVersion);
        ToolHttp.requireHttps(url);
        Files.createDirectories(zipCache);
        Path zip = zipCache.resolve("ivy-" + ivyVersion + ".zip");
        ToolVerifier.Outcome outcome = null;
        if (Files.isRegularFile(zip)) {
            try {
                outcome = verifier.verify(Ivy.INSTANCE, ivyVersion, null, zip);
                note(progress, "Using cached zip " + zip.getFileName());
            } catch (VerificationException stale) {
                note(progress, "Cached zip failed its check; downloading again");
            }
        }
        if (outcome == null) {
            note(progress, "GET " + url);
            downloader.download(url, zip, progress);
            phase(progress, "Verifying " + zip.getFileName());
            outcome = verifier.verify(Ivy.INSTANCE, ivyVersion, null, zip);
        }
        note(progress, outcome.message());
        Path folder = ToolLayout.folder(root);
        Files.createDirectories(folder);
        Path unpacked = folder.resolve(".unpack-" + System.currentTimeMillis());
        try {
            phase(progress, "Unpacking " + zip.getFileName());
            ZipInstaller.unzip(zip, unpacked);
            Path jar = findJar(unpacked);
            try (ZipFile file = new ZipFile(jar.toFile())) {
                if (file.getEntry(ANTLIB) == null) {
                    throw new IOException(jar.getFileName() + " has no " + ANTLIB + ", so it is not an Ivy jar for Ant");
                }
            }
            List<IvyJar> old = detect(antHome);
            Path target = lib.resolve("ivy-" + ivyVersion + ".jar");
            Path part = lib.resolve("ivy-" + ivyVersion + ".jar.part");
            phase(progress, "Copying into " + lib);
            try {
                Files.copy(jar, part, StandardCopyOption.REPLACE_EXISTING);
                mover.move(part, target);
            } catch (IOException | RuntimeException ex) {
                Files.deleteIfExists(part);
                throw ex;
            }
            deleteAll(old, "replace", INSTALL_AGAIN, progress);
        } finally {
            ZipInstaller.deleteRecursively(unpacked);
        }
        return outcome;
    }

    /** Deletes every Ivy jar in the Ant's {@code lib}. */
    public void remove(ToolInstallation ant, Path root) throws IOException {
        Path antHome = managedHome(ant, root);
        deleteAll(detect(antHome), "remove", "Remove Ivy", null);
    }

    /** Deletes every Ivy jar except the one(s) whose version is {@code keepVersion} (ignoring case). Nothing is downloaded. */
    public void removeOthers(ToolInstallation ant, String keepVersion, Path root) throws IOException {
        Path antHome = managedHome(ant, root);
        List<IvyJar> others = detect(antHome).stream()
                .filter(jar -> jar.versionOrNull() == null || !jar.versionOrNull().equalsIgnoreCase(keepVersion))
                .toList();
        deleteAll(others, "replace", INSTALL_AGAIN, null);
    }

    private static final String INSTALL_AGAIN = "Install Ivy";

    private static void deleteAll(List<IvyJar> jars, String action, String again, ZipInstaller.InstallProgress progress)
            throws IOException {
        for (IvyJar jar : jars) {
            try {
                Files.delete(jar.path());
                note(progress, "Removed " + jar.path().getFileName());
            } catch (IOException ex) {
                throw new IOException("Could not " + action + " " + jar.path().getFileName()
                        + ", it may be in use by a running build: " + ex.getMessage()
                        + " Close any running builds that use this Ant, then choose " + again + " again to finish.", ex);
            }
        }
    }

    private static Path managedHome(ToolInstallation ant, Path root) throws IOException {
        Path home = Path.of(ant.path()).toAbsolutePath().normalize();
        Path folder = ToolLayout.folder(root).toAbsolutePath().normalize();
        if (home.getParent() == null || !home.getParent().equals(folder)) {
            throw new IOException("Refusing to change a folder outside " + folder + ": " + home);
        }
        if (ant.pinned()) {
            throw new IOException("Ant " + ant.version() + " is pinned. Unpin it first.");
        }
        return home;
    }

    /** The one jar named like Ivy's directly inside the zip's single top folder. */
    private static Path findJar(Path unpacked) throws IOException {
        List<Path> tops;
        try (var children = Files.list(unpacked)) {
            tops = children.filter(Files::isDirectory).toList();
        }
        if (tops.size() != 1) {
            throw new IOException("Expected one folder in the Ivy zip, found " + tops.size());
        }
        List<Path> jars;
        try (var children = Files.list(tops.get(0))) {
            jars = children.filter(Files::isRegularFile).filter(path -> isIvyJar(path.getFileName().toString())).toList();
        }
        if (jars.size() != 1) {
            throw new IOException("Expected one ivy jar in the Ivy zip, found " + jars.size());
        }
        return jars.get(0);
    }

    private static void note(ZipInstaller.InstallProgress progress, String line) {
        if (progress != null) {
            progress.log(line);
        }
    }

    private static void phase(ZipInstaller.InstallProgress progress, String phase) {
        if (progress != null) {
            progress.phase(phase);
        }
    }
}
