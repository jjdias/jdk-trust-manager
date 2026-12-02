package dev.jdktrustmanager.ui;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.jdktrustmanager.buildtools.IvyInstaller.IvyJar;
import dev.jdktrustmanager.model.Tool;
import dev.jdktrustmanager.model.ToolInstallation;
import dev.jdktrustmanager.model.ToolSource;
import dev.jdktrustmanager.model.Verification;
import java.time.Instant;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class ToolInstalledPaneTest {

    private static ToolInstallation ant() {
        return new ToolInstallation(Tool.ANT, "1.10.15", "C:\\Java\\build-tools\\ant-1.10.15", ToolSource.DOWNLOADED,
                Verification.SIGNATURE, Instant.EPOCH, false, false, null);
    }

    @Test
    void labelAppendsTheIvyVersion() {
        String text = ToolInstalledPane.label(ant(), List.of(new IvyJar(Path.of("ivy-2.5.3.jar"), "2.5.3")));
        assertTrue(text.contains("   [Ivy 2.5.3]"));
    }

    @Test
    void labelShowsBareIvyWhenTheVersionIsUnknown() {
        String text = ToolInstalledPane.label(ant(), List.of(new IvyJar(Path.of("ivy.jar"), null)));
        assertTrue(text.contains("   [Ivy]"));
    }

    @Test
    void labelHasNoIvyTagWithoutIvy() {
        assertFalse(ToolInstalledPane.label(ant(), List.of()).contains("Ivy"));
        assertFalse(ToolInstalledPane.label(ant()).contains("Ivy"));
    }
}
