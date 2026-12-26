package dev.jdktrustmanager.profiles;

import dev.jdktrustmanager.model.Profile;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/** Writes the profile terminal scripts under {@code <root>\profiles} and removes the app's own scripts that are no longer needed. */
public final class ProfileScripts {

    private ProfileScripts() {
    }

    public static Path folder(Path root) {
        return root.resolve("profiles");
    }

    /** Writes or overwrites {@code profile}'s script and returns its path. Refuses to overwrite a file the app didn't write. */
    public static Path write(Path root, List<Profile> all, Profile profile) throws IOException {
        return write(root, ProfileScript.fileNames(withProfile(all, profile), headers(root)), profile);
    }

    private static Path write(Path root, Map<String, String> names, Profile profile) throws IOException {
        Path target = folder(root).resolve(names.get(profile.name()) + ".cmd");
        if (Files.exists(target) && !marked(target)) {
            throw new IOException(target.getFileName() + " wasn't written by JDK Trust Manager, so it was left alone. Rename or remove it.");
        }
        Files.createDirectories(target.getParent());
        Path part = target.resolveSibling(target.getFileName() + ".part");
        Files.writeString(part, ProfileScript.text(ProfileResolver.resolve(profile, root)), StandardCharsets.UTF_8);
        try {
            Files.move(part, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(part);
        }
        return target;
    }

    /**
     * Writes every profile's script, then deletes the app's scripts that belong to no profile. A file in the way that
     * the app didn't write is skipped and the rest still sync; the first such refusal is thrown at the end.
     */
    public static void sync(Path root, List<Profile> all) throws IOException {
        IOException first = null;
        Set<String> keep = new HashSet<>();
        Map<String, String> names = ProfileScript.fileNames(all, headers(root));
        for (String name : names.values()) {
            keep.add((name + ".cmd").toLowerCase(Locale.ROOT));
        }
        for (Profile profile : all) {
            try {
                write(root, names, profile);
            } catch (IOException ex) {
                if (first == null) {
                    first = ex;
                }
            }
        }
        for (Path script : scripts(root)) {
            if (!keep.contains(script.getFileName().toString().toLowerCase(Locale.ROOT)) && marked(script)) {
                Files.deleteIfExists(script);
            }
        }
        if (first != null) {
            throw first;
        }
    }

    private static List<Path> scripts(Path root) throws IOException {
        Path folder = folder(root);
        if (!Files.isDirectory(folder)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(folder)) {
            return files.filter(file -> file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".cmd")).toList();
        }
    }

    /** Line 2 of every script the app wrote, by file name without {@code .cmd}. */
    private static Map<String, String> headers(Path root) throws IOException {
        Map<String, String> headers = new HashMap<>();
        for (Path script : scripts(root)) {
            String header = header(script);
            if (header != null) {
                String file = script.getFileName().toString();
                headers.put(file.substring(0, file.length() - ".cmd".length()), header);
            }
        }
        return headers;
    }

    private static List<Profile> withProfile(List<Profile> all, Profile profile) {
        if (all.stream().anyMatch(item -> item.name().equals(profile.name()))) {
            return all;
        }
        List<Profile> extended = new java.util.ArrayList<>(all);
        extended.add(profile);
        return extended;
    }

    static boolean marked(Path file) {
        return header(file) != null;
    }

    /** Line 2 when it starts with the app's marker, otherwise null. Unreadable files count as not marked. */
    private static String header(Path file) {
        try {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            return lines.size() > 1 && lines.get(1).startsWith(ProfileScript.MARKER) ? lines.get(1) : null;
        } catch (IOException ex) {
            return null;
        }
    }
}
