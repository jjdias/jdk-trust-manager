package dev.jdktrustmanager.intellij;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class IdeaConfigsTest {

    @TempDir
    Path tmp;

    @Test
    void findsIdeaConfigsOnly() throws IOException {
        Path base = tmp.resolve("JetBrains");
        Files.createDirectories(base.resolve("IntelliJIdea2026.3"));
        Files.createDirectories(base.resolve("IdeaIC2025.2"));
        Files.createDirectories(base.resolve("RubyMine2026.2"));
        Files.writeString(base.resolve("IntelliJIdea.txt"), "x");
        assertEquals(List.of(base.resolve("IdeaIC2025.2"), base.resolve("IntelliJIdea2026.3")), IdeaConfigs.find(base));
    }

    @Test
    void missingBaseGivesNothing() throws IOException {
        assertEquals(List.of(), IdeaConfigs.find(null));
        assertEquals(List.of(), IdeaConfigs.find(tmp.resolve("nope")));
    }


    @Test
    void ideaCommandIsRecognised() {
        org.junit.jupiter.api.Assertions.assertTrue(IdeaConfigs.isIdea("C:\\Program Files\\JetBrains\\bin\\IDEA64.EXE"));
        org.junit.jupiter.api.Assertions.assertFalse(IdeaConfigs.isIdea("C:\\x\\rubymine64.exe"));
    }

    @Test
    void invalidCommandPathIsNotIdea() {
        org.junit.jupiter.api.Assertions.assertFalse(IdeaConfigs.isIdea("C:\\bad|<name>\\idea64.exe\u0000"));
    }
}
