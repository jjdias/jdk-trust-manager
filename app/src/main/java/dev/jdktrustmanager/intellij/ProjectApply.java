package dev.jdktrustmanager.intellij;

import dev.jdktrustmanager.model.Tool;
import dev.jdktrustmanager.profiles.ProfileResolver;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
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

    /** Summary lines plus the new content of each file, in write order. */
    public record ApplyPlan(List<String> summary, Map<Path, String> files) {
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
        List<String> names = new ArrayList<>();
        for (Path config : configs) {
            names.add(config.getFileName().toString());
            Path table = config.resolve("options").resolve("jdk.table.xml");
            files.put(table, JdkTable.update(read(table), jdk));
        }
        List<String> summary = new ArrayList<>();
        summary.add("Register " + sdk + " in " + join(names));
        summary.add("Project JDK: " + sdk + " (language level " + jdk.major() + ")");
        Path misc = idea.resolve("misc.xml");
        files.put(misc, ProjectFiles.misc(read(misc), sdk, jdk.major()));

        ProfileResolver.Slot maven = resolved.tools().get(Tool.MAVEN);
        if (maven != null) {
            if (maven.installed()) {
                Path workspace = idea.resolve("workspace.xml");
                files.put(workspace, ProjectFiles.workspace(read(workspace), maven.folder(), sdk));
                summary.add("Maven: " + maven.folder() + ", importer JDK " + sdk);
            } else {
                summary.add(maven.label() + ": skipped, not installed");
            }
        }
        ProfileResolver.Slot gradle = resolved.tools().get(Tool.GRADLE);
        if (gradle != null) {
            if (gradle.installed()) {
                Path gradleXml = idea.resolve("gradle.xml");
                Optional<String> text = ProjectFiles.gradle(read(gradleXml), gradle.folder(), sdk);
                if (text.isPresent()) {
                    files.put(gradleXml, text.get());
                    summary.add("Gradle: " + gradle.folder() + ", JVM " + sdk);
                } else {
                    summary.add("Gradle: skipped, the project isn't linked to Gradle in IntelliJ");
                }
            } else {
                summary.add(gradle.label() + ": skipped, not installed");
            }
        }
        return new ApplyPlan(List.copyOf(summary), files);
    }

    public static void write(ApplyPlan plan, BooleanSupplier ideaRunning) throws IOException {
        if (ideaRunning.getAsBoolean()) {
            throw new IOException(RUNNING);
        }
        Map<Path, Boolean> restorable = new LinkedHashMap<>();
        try {
            for (Map.Entry<Path, String> entry : plan.files().entrySet()) {
                Path file = entry.getKey();
                boolean exists = Files.exists(file);
                Path parent = file.getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
                if (exists) {
                    Files.copy(file, backup(file), StandardCopyOption.REPLACE_EXISTING);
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
        } catch (IOException | RuntimeException failure) {
            rollback(plan, restorable, failure);
            throw failure;
        }
    }

    private static void rollback(ApplyPlan plan, Map<Path, Boolean> restorable, Exception failure) {
        for (Path file : plan.files().keySet()) {
            Boolean had = restorable.get(file);
            try {
                if (had == null) {
                    continue;
                }
                Files.deleteIfExists(part(file));
                if (had) {
                    Path backup = backup(file);
                    if (Files.exists(backup)) {
                        Files.copy(backup, file, StandardCopyOption.REPLACE_EXISTING);
                    }
                } else {
                    Files.deleteIfExists(file);
                }
            } catch (IOException | RuntimeException e) {
                failure.addSuppressed(e);
            }
        }
    }

    private static Path backup(Path file) {
        return file.resolveSibling(file.getFileName() + ".jkm-backup");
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
