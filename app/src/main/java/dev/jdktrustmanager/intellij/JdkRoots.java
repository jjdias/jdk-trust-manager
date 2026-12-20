package dev.jdktrustmanager.intellij;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** Reads a JDK home and gives the name, version and roots IntelliJ wants in jdk.table.xml. */
public final class JdkRoots {

    public record JdkInfo(String name, Path home, int major, String version, List<String> classRoots,
            List<String> sourceRoots) {
    }

    private JdkRoots() {
    }

    public static JdkInfo read(Path home, int major) throws IOException {
        String name = home.getFileName().toString();
        String url = slashes(home);
        Map<String, String> release = readRelease(home.resolve("release"));
        String javaVersion = release.getOrDefault("JAVA_VERSION", String.valueOf(major));
        String version = "java version \"" + javaVersion + "\"";
        List<String> classRoots = new ArrayList<>();
        List<String> sourceRoots = new ArrayList<>();
        if (major >= 9) {
            List<String> modules = modules(home, release);
            if (modules.isEmpty()) {
                throw new IOException("Can't read the modules of " + name + ".");
            }
            boolean hasSources = Files.isRegularFile(home.resolve("lib").resolve("src.zip"));
            for (String module : modules) {
                classRoots.add("jrt://" + url + "!/" + module);
                if (hasSources) {
                    sourceRoots.add("jar://" + url + "/lib/src.zip!/" + module);
                }
            }
        } else {
            addJars(home.resolve("jre").resolve("lib"), classRoots);
            addJars(home.resolve("jre").resolve("lib").resolve("ext"), classRoots);
            if (Files.isRegularFile(home.resolve("src.zip"))) {
                sourceRoots.add("jar://" + url + "/src.zip!/");
            }
        }
        return new JdkInfo(name, home, major, version, List.copyOf(classRoots), List.copyOf(sourceRoots));
    }

    private static List<String> modules(Path home, Map<String, String> release) throws IOException {
        String line = release.get("MODULES");
        if (line != null && !line.isBlank()) {
            return List.of(line.trim().split("\\s+"));
        }
        Path jmods = home.resolve("jmods");
        if (!Files.isDirectory(jmods)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(jmods)) {
            return files.map(p -> p.getFileName().toString())
                    .filter(n -> n.endsWith(".jmod"))
                    .map(n -> n.substring(0, n.length() - ".jmod".length()))
                    .sorted()
                    .toList();
        }
    }

    private static void addJars(Path dir, List<String> into) throws IOException {
        if (!Files.isDirectory(dir)) {
            return;
        }
        try (Stream<Path> files = Files.list(dir)) {
            files.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().endsWith(".jar"))
                    .sorted()
                    .forEach(p -> into.add("jar://" + slashes(p) + "!/"));
        }
    }

    private static Map<String, String> readRelease(Path file) throws IOException {
        Map<String, String> values = new HashMap<>();
        if (!Files.isRegularFile(file)) {
            return values;
        }
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            int eq = line.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String value = line.substring(eq + 1).trim();
            if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
                value = value.substring(1, value.length() - 1);
            }
            values.put(line.substring(0, eq).trim(), value);
        }
        return values;
    }

    private static String slashes(Path path) {
        return path.toString().replace('\\', '/');
    }
}
