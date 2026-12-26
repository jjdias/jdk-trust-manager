package dev.jdktrustmanager.intellij;

import dev.jdktrustmanager.model.Tool;
import dev.jdktrustmanager.profiles.ProfileResolver;
import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/** Checks everything, builds the new file contents, and writes them with backups and rollback. */
public final class ProjectApply {

    /**
     * Summary lines, the new content of each file in write order, and each file's text when planned
     * (empty if it didn't exist), so the write can refuse files that changed since.
     */
    public record ApplyPlan(List<String> summary, Map<Path, String> files, Map<Path, Optional<String>> originals) {
    }

    /** Reads or parses one file; an IOException from it is reported with the file's path. */
    private interface FileStep<T> {
        T apply(String text) throws IOException;
    }

    static final String RUNNING = "Close IntelliJ IDEA first. It overwrites these files when it exits.";

    private ProjectApply() {
    }

    public static ApplyPlan plan(ProfileResolver.Resolved resolved, Path project, List<Path> configs,
            BooleanSupplier ideaRunning) throws IOException {
        Path idea = project.resolve(".idea");
        if (!Files.isDirectory(idea)) {
            throw new IOException(
                    "This folder has no .idea folder. Open it in IntelliJ once, close IntelliJ, then apply again.");
        }
        if (!resolved.jdk().installed()) {
            throw new IOException("Install " + resolved.jdk().label() + " first.");
        }
        if (configs.isEmpty()) {
            throw new IOException("IntelliJ IDEA wasn't found in %APPDATA%\\JetBrains.");
        }
        if (ideaRunning.getAsBoolean()) {
            throw new IOException(RUNNING);
        }
        JdkRoots.JdkInfo jdk = JdkRoots.read(resolved.jdk().folder(), resolved.profile().jdk().major());
        String sdk = jdk.name();
        Map<Path, String> files = new LinkedHashMap<>();
        Map<Path, Optional<String>> originals = new LinkedHashMap<>();
        List<String> names = new ArrayList<>();
        for (Path config : configs) {
            String configName = config.getFileName().toString();
            names.add(configName);
            Path table = config.resolve("options").resolve("jdk.table.xml");
            try {
                files.put(table, step(table, originals, text -> JdkTable.update(text, jdk)));
            } catch (SdkNameTakenException e) {
                throw e.in(configName);
            }
        }
        List<String> summary = new ArrayList<>();
        summary.add("Register " + sdk + " in " + join(names));
        summary.add("Project JDK: " + sdk + " (language level " + jdk.major() + ")");
        Path misc = idea.resolve("misc.xml");
        files.put(misc, step(misc, originals, text -> ProjectFiles.misc(text, sdk, jdk.major())));

        ProfileResolver.Slot maven = resolved.tools().get(Tool.MAVEN);
        if (maven != null) {
            if (maven.installed()) {
                Path workspace = idea.resolve("workspace.xml");
                files.put(workspace, step(workspace, originals,
                        text -> ProjectFiles.workspace(text, maven.folder(), sdk)));
                summary.add("Maven: " + maven.folder() + ", importer JDK " + sdk);
            } else {
                summary.add(maven.label() + ": skipped, not installed");
            }
        }
        ProfileResolver.Slot gradle = resolved.tools().get(Tool.GRADLE);
        if (gradle != null) {
            if (gradle.installed()) {
                Path gradleXml = idea.resolve("gradle.xml");
                Optional<String> text = step(gradleXml, originals,
                        t -> ProjectFiles.gradle(t, gradle.folder(), sdk));
                if (text.isPresent()) {
                    files.put(gradleXml, text.get());
                    boolean wrapper = ProjectFiles.usesGradleWrapper(originals.get(gradleXml).orElseThrow());
                    summary.add("Gradle: " + gradle.folder() + (wrapper ? " instead of the wrapper" : "") + ", JVM " + sdk);
                } else {
                    summary.add("Gradle: skipped, the project isn't linked to Gradle in IntelliJ");
                }
            } else {
                summary.add(gradle.label() + ": skipped, not installed");
            }
        }
        originals.keySet().retainAll(files.keySet());
        return new ApplyPlan(List.copyOf(summary), files, originals);
    }

    /** Reads the file, records its text, and runs the step; other IOExceptions name the file. */
    private static <T> T step(Path file, Map<Path, Optional<String>> originals, FileStep<T> step)
            throws IOException {
        try {
            String text = read(file);
            originals.put(file, Optional.ofNullable(text));
            return step.apply(text);
        } catch (SdkNameTakenException e) {
            throw e;
        } catch (IOException e) {
            throw cantRead(file, e);
        }
    }

    /** Java's own message for these is often just the path again, or a decoder detail. */
    private static IOException cantRead(Path file, IOException e) {
        String reason;
        if (e instanceof AccessDeniedException) {
            reason = "access denied";
        } else if (e instanceof NoSuchFileException) {
            reason = "the file is gone";
        } else if (e instanceof FileSystemException system && system.getReason() != null) {
            reason = system.getReason().strip();
        } else if (e instanceof CharacterCodingException) {
            reason = "not UTF-8 text";
        } else {
            reason = e.getMessage();
        }
        return new IOException("Can't read " + file + ": " + reason, e);
    }

    public static void write(ApplyPlan plan, BooleanSupplier ideaRunning) throws IOException {
        if (ideaRunning.getAsBoolean()) {
            throw new IOException(RUNNING);
        }
        for (Path file : plan.files().keySet()) {
            Optional<String> was = plan.originals().get(file);
            String now;
            try {
                now = read(file);
            } catch (IOException e) {
                throw cantRead(file, e);
            }
            if (was == null || !was.equals(Optional.ofNullable(now))) {
                throw new IOException(file + " changed after the check. Apply again.");
            }
        }
        for (Path file : plan.files().keySet()) {
            if (Files.exists(newBackup(file))) {
                throw new IOException(newBackup(file) + " is left from an apply that didn't finish and may hold"
                        + " your earlier file. Move it away, then apply again.");
            }
            if (Files.isDirectory(backup(file))) {
                throw new IOException(backup(file) + " is a folder. Move it away, then apply again.");
            }
        }
        Map<Path, Boolean> restorable = new LinkedHashMap<>();
        List<Path> createdFolders = new ArrayList<>();
        try {
            for (Map.Entry<Path, String> entry : plan.files().entrySet()) {
                Path file = entry.getKey();
                boolean exists = Files.exists(file);
                createFolders(file.getParent(), createdFolders);
                if (exists) {
                    Files.copy(file, newBackup(file), StandardCopyOption.REPLACE_EXISTING);
                    restorable.put(file, true);
                } else {
                    restorable.put(file, false);
                }
                Path part = part(file);
                Files.writeString(part, entry.getValue());
                try {
                    Files.move(part, file, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
                }
            }
            for (Map.Entry<Path, Boolean> entry : restorable.entrySet()) {
                if (entry.getValue()) {
                    Path file = entry.getKey();
                    Files.move(newBackup(file), backup(file), StandardCopyOption.REPLACE_EXISTING);
                }
            }
        } catch (IOException | RuntimeException failure) {
            List<String> lost = rollback(plan, restorable, createdFolders, failure);
            if (lost.isEmpty()) {
                throw failure;
            }
            String reason = failure.getMessage() == null ? failure.toString() : failure.getMessage();
            throw new IOException(reason + "\n" + String.join("\n", lost), failure);
        }
    }

    /** Creates {@code folder} and its missing parents, recording each one created, outermost first. */
    private static void createFolders(Path folder, List<Path> created) throws IOException {
        if (folder == null || Files.isDirectory(folder)) {
            return;
        }
        List<Path> missing = new ArrayList<>();
        for (Path p = folder; p != null && !Files.exists(p); p = p.getParent()) {
            missing.add(0, p);
        }
        for (Path p : missing) {
            Files.createDirectory(p);
            created.add(p);
        }
    }

    /** Puts the files back and returns a line for each one it couldn't, saying where the earlier version is. */
    private static List<String> rollback(ApplyPlan plan, Map<Path, Boolean> restorable, List<Path> createdFolders,
            Exception failure) {
        List<String> lost = new ArrayList<>();
        for (Path file : plan.files().keySet()) {
            Boolean had = restorable.get(file);
            try {
                if (had == null) {
                    continue;
                }
                if (had) {
                    Path saved = Files.exists(newBackup(file)) ? newBackup(file) : backup(file);
                    try {
                        // A file that was never replaced (locked, say) is already right.
                        if (!Files.isRegularFile(file) || Files.mismatch(saved, file) != -1) {
                            Files.copy(saved, file, StandardCopyOption.REPLACE_EXISTING);
                        }
                    } catch (IOException | RuntimeException e) {
                        lost.add("Couldn't put back " + file + ". Your earlier version is in " + saved + ".");
                        throw e;
                    }
                    Files.deleteIfExists(newBackup(file));
                    Files.deleteIfExists(part(file));
                } else {
                    Files.deleteIfExists(part(file));
                    Files.deleteIfExists(file);
                }
            } catch (IOException | RuntimeException e) {
                failure.addSuppressed(e);
            }
        }
        for (int i = createdFolders.size() - 1; i >= 0; i--) {
            try {
                Files.deleteIfExists(createdFolders.get(i));
            } catch (IOException | RuntimeException e) {
                failure.addSuppressed(e);
            }
        }
        return lost;
    }

    private static Path backup(Path file) {
        return file.resolveSibling(file.getFileName() + ".jkm-backup");
    }

    /** This apply's copy of the file, which becomes the backup only when every file was written. */
    private static Path newBackup(Path file) {
        return file.resolveSibling(file.getFileName() + ".jkm-backup.new");
    }

    private static Path part(Path file) {
        return file.resolveSibling(file.getFileName() + ".part");
    }

    private static String read(Path file) throws IOException {
        return Files.exists(file) ? Files.readString(file) : null;
    }

    private static String join(List<String> names) {
        if (names.size() == 1) {
            return names.get(0);
        }
        return String.join(", ", names.subList(0, names.size() - 1)) + " and " + names.get(names.size() - 1);
    }
}
