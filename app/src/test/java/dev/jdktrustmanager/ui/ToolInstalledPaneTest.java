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
    void labelListsEveryIvyVersionInDetectionOrder() {
        String text = ToolInstalledPane.label(ant(), List.of(new IvyJar(Path.of("ivy-2.4.0.jar"), "2.4.0"),
                new IvyJar(Path.of("ivy-2.5.3.jar"), "2.5.3")));
        assertTrue(text.contains("   [Ivy 2.4.0, 2.5.3]"));
    }

    @Test
    void labelShowsQuestionMarkForAnUnknownVersionAmongSeveral() {
        String text = ToolInstalledPane.label(ant(), List.of(new IvyJar(Path.of("ivy.jar"), null),
                new IvyJar(Path.of("ivy-2.5.3.jar"), "2.5.3")));
        assertTrue(text.contains("   [Ivy ?, 2.5.3]"));
    }

    @Test
    void pickedVersionWithOtherJarsFinishesTheReplace() {
        List<IvyJar> both = List.of(new IvyJar(Path.of("ivy-2.4.0.jar"), "2.4.0"), new IvyJar(Path.of("ivy-2.5.3.jar"), "2.5.3"));
        assertTrue(ToolInstalledPane.finishesReplace(both, "2.5.3"));
        assertFalse(ToolInstalledPane.finishesReplace(List.of(new IvyJar(Path.of("ivy-2.5.3.jar"), "2.5.3")), "2.5.3"));
        assertFalse(ToolInstalledPane.finishesReplace(both, "2.6.0"));
        assertFalse(ToolInstalledPane.finishesReplace(List.of(), "2.5.3"));
    }

    @Test
    void otherJarNamesExcludeTheKeptVersion() {
        List<IvyJar> both = List.of(new IvyJar(Path.of("ivy-2.4.0.jar"), "2.4.0"), new IvyJar(Path.of("ivy-2.5.3.jar"), "2.5.3"));
        assertTrue(ToolInstalledPane.otherJarNames(both, "2.5.3").equals(List.of("ivy-2.4.0.jar")));
    }

    @Test
    void emptyListMessageMentionsPreReleases() {
        assertTrue(ToolInstalledPane.NO_VERSIONS.contains("pre-releases"));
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

    @Test
    void pinnedAntIsRefused() {
        ToolInstallation pinned = new ToolInstallation(Tool.ANT, "1.10.15", "C:\\ant", ToolSource.DOWNLOADED,
                Verification.SIGNATURE, Instant.EPOCH, false, true, null);
        assertTrue(ToolInstalledPane.pinnedRefusal(pinned).equals("Ant 1.10.15 is pinned. Unpin it first."));
        assertTrue(ToolInstalledPane.pinnedRefusal(ant()) == null);
    }

    @Test
    void samePickIsAlreadyInstalledIgnoringCase() {
        List<IvyJar> jars = List.of(new IvyJar(Path.of("ivy-2.5.3.jar"), "2.5.3"), new IvyJar(Path.of("ivy.jar"), null));
        assertTrue(ToolInstalledPane.alreadyInstalled(jars, "2.5.3"));
        assertTrue(ToolInstalledPane.alreadyInstalled(List.of(new IvyJar(Path.of("ivy.jar"), "2.6.0-RC1")), "2.6.0-rc1"));
        assertFalse(ToolInstalledPane.alreadyInstalled(jars, "2.4.0"));
        assertFalse(ToolInstalledPane.alreadyInstalled(List.of(), "2.5.3"));
    }
}
