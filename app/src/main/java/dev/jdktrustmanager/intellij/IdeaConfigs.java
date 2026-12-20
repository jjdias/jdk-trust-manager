package dev.jdktrustmanager.intellij;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** Finds IntelliJ IDEA config folders and tells whether IntelliJ is running. */
public final class IdeaConfigs {

    private IdeaConfigs() {
    }

    /** Folders directly under the JetBrains base starting with IntelliJIdea or IdeaIC, sorted by name. */
    public static List<Path> find(Path jetbrainsBaseOrNull) throws IOException {
        if (jetbrainsBaseOrNull == null || !Files.isDirectory(jetbrainsBaseOrNull)) {
            return List.of();
        }
        try (Stream<Path> children = Files.list(jetbrainsBaseOrNull)) {
            return children.filter(Files::isDirectory)
                    .filter(p -> {
                        String name = p.getFileName().toString();
                        return name.startsWith("IntelliJIdea") || name.startsWith("IdeaIC");
                    })
                    .sorted((a, b) -> a.getFileName().toString().compareTo(b.getFileName().toString()))
                    .toList();
        }
    }

    /** True when a process named idea64.exe or idea.exe is running. */
    public static boolean running() {
        return ProcessHandle.allProcesses().anyMatch(p -> p.info().command().map(IdeaConfigs::isIdea).orElse(false));
    }

    /** True when this command line's program is idea64.exe or idea.exe. */
    static boolean isIdea(String command) {
        Path name;
        try {
            name = Path.of(command).getFileName();
        } catch (InvalidPathException e) {
            return false;
        }
        String n = name == null ? "" : name.toString().toLowerCase(Locale.ROOT);
        return n.equals("idea64.exe") || n.equals("idea.exe");
    }
}
