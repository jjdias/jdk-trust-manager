package dev.jdktrustmanager.intellij;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.jdktrustmanager.intellij.ProjectApply.ApplyPlan;
import dev.jdktrustmanager.model.JdkRef;
import dev.jdktrustmanager.model.Profile;
import dev.jdktrustmanager.profiles.ProfileResolver;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.AbstractMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProjectApplyTest {

    private static final String RUNNING = "Close IntelliJ IDEA first. It overwrites these files when it exits.";

    @TempDir
    Path tmp;

    Path root;
    Path idea;
    Path cfgIC;
    Path cfgU;
    Path mavenHome;
    Path gradleHome;

    private static void file(Path path, String content) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, content);
    }

    @BeforeEach
    void setUp() throws IOException {
        root = tmp.resolve("root");
        Path jdk = root.resolve("temurin-17");
        file(jdk.resolve("release"), "JAVA_VERSION=\"17.0.13\"\nMODULES=\"java.base java.logging\"\n");
        file(jdk.resolve("bin/java.exe"), "x");
        mavenHome = root.resolve("build-tools").resolve("maven-3.9.9");
        file(mavenHome.resolve("bin/mvn.cmd"), "x");
        gradleHome = root.resolve("build-tools").resolve("gradle-8.10");
        file(gradleHome.resolve("bin/gradle.bat"), "x");
        idea = tmp.resolve("proj").resolve(".idea");
        Files.createDirectories(idea);
        cfgIC = tmp.resolve("JetBrains").resolve("IdeaIC2025.2");
        cfgU = tmp.resolve("JetBrains").resolve("IntelliJIdea2026.3");
        Files.createDirectories(cfgIC);
        Files.createDirectories(cfgU);
    }

    private ProfileResolver.Resolved resolved(String maven, String gradle) {
        return ProfileResolver.resolve(new Profile("p", new JdkRef("temurin", 17), maven, null, gradle), root);
    }

    private ApplyPlan plan(ProfileResolver.Resolved r) throws IOException {
        return ProjectApply.plan(r, tmp.resolve("proj"), List.of(cfgIC, cfgU), () -> false);
    }

    private Map<Path, String> snapshot() throws IOException {
        Map<Path, String> all = new LinkedHashMap<>();
        try (Stream<Path> walk = Files.walk(tmp)) {
            for (Path p : walk.filter(Files::isRegularFile).sorted().toList()) {
                all.put(p, Files.readString(p));
            }
        }
        return all;
    }

    private static final String LINKED = "<project version=\"4\"><component name=\"GradleSettings\">"
            + "<option name=\"linkedExternalProjectsSettings\"><GradleProjectSettings>"
            + "<option name=\"externalProjectPath\" value=\"$PROJECT_DIR$\"/></GradleProjectSettings>"
            + "</option></component></project>";

    @Test
    void planListsEveryChange() throws IOException {
        ApplyPlan plan = plan(resolved("3.9.9", "8.10"));
        assertEquals(List.of(
                "Register temurin-17 in IdeaIC2025.2 and IntelliJIdea2026.3",
                "Project JDK: temurin-17 (language level 17)",
                "Maven: " + mavenHome + ", importer JDK temurin-17",
                "Gradle: skipped, the project isn't linked to Gradle in IntelliJ"), plan.summary());
        assertEquals(List.of(cfgIC.resolve("options/jdk.table.xml"), cfgU.resolve("options/jdk.table.xml"),
                idea.resolve("misc.xml"), idea.resolve("workspace.xml")), List.copyOf(plan.files().keySet()));
    }

    @Test
    void linkedGradleIsWritten() throws IOException {
        file(idea.resolve("gradle.xml"), LINKED);
        ApplyPlan plan = plan(resolved("3.9.9", "8.10"));
        assertTrue(plan.summary().contains("Gradle: " + gradleHome + " instead of the wrapper, JVM temurin-17"));
        assertEquals(idea.resolve("gradle.xml"), List.copyOf(plan.files().keySet()).get(4));
    }

    @Test
    void missingToolIsSkipped() throws IOException {
        ApplyPlan plan = plan(resolved("3.3.9", null));
        assertTrue(plan.summary().contains("Maven 3.3.9: skipped, not installed"));
        assertFalse(plan.files().containsKey(idea.resolve("workspace.xml")));
    }

    @Test
    void refusesFolderWithoutIdea() throws IOException {
        Files.delete(idea);
        IOException ex = assertThrows(IOException.class, () -> plan(resolved(null, null)));
        assertEquals("This folder has no .idea folder. Open it in IntelliJ once, close IntelliJ, then apply again.",
                ex.getMessage());
    }

    @Test
    void refusesMissingJdk() {
        ProfileResolver.Resolved r = ProfileResolver.resolve(
                new Profile("p", new JdkRef("temurin", 21), null, null, null), root);
        IOException ex = assertThrows(IOException.class, () -> plan(r));
        assertEquals("Install temurin 21 first.", ex.getMessage());
    }

    @Test
    void refusesWhenNoIntellijFound() {
        IOException ex = assertThrows(IOException.class,
                () -> ProjectApply.plan(resolved(null, null), tmp.resolve("proj"), List.of(), () -> false));
        assertEquals("IntelliJ IDEA wasn't found in %APPDATA%\\JetBrains.", ex.getMessage());
    }

    @Test
    void refusesWhileIntellijRuns() throws IOException {
        IOException ex = assertThrows(IOException.class,
                () -> ProjectApply.plan(resolved(null, null), tmp.resolve("proj"), List.of(cfgIC), () -> true));
        assertEquals(RUNNING, ex.getMessage());
        ApplyPlan plan = plan(resolved(null, null));
        IOException ex2 = assertThrows(IOException.class, () -> ProjectApply.write(plan, () -> true));
        assertEquals(RUNNING, ex2.getMessage());
    }

    @Test
    void nameClashInSecondConfigWritesNothing() throws IOException {
        file(cfgU.resolve("options/jdk.table.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <application>
                  <component name="ProjectJdkTable">
                    <jdk version="2">
                      <name value="temurin-17" />
                      <type value="JavaSDK" />
                      <homePath value="D:/other" />
                    </jdk>
                  </component>
                </application>
                """);
        Map<Path, String> before = snapshot();
        SdkNameTakenException ex = assertThrows(SdkNameTakenException.class, () -> plan(resolved("3.9.9", null)));
        assertEquals("IntelliJ already has a JDK called temurin-17 that points to D:\\other in IntelliJIdea2026.3. "
                + "Rename it in IntelliJ, then apply again.", ex.getMessage());
        assertEquals(before, snapshot());
    }

    @Test
    void unreadableFileIsNamed() throws IOException {
        Path table = cfgU.resolve("options/jdk.table.xml");
        file(table, "not xml");
        IOException ex = assertThrows(IOException.class, () -> plan(resolved(null, null)));
        assertTrue(ex.getMessage().startsWith("Can't read " + table + ": Not valid XML: "), ex.getMessage());
        assertTrue(ex.getCause() != null);
    }

    @Test
    void fileChangedAfterPlanWritesNothing() throws IOException {
        file(idea.resolve("misc.xml"), "<project version=\"4\"/>");
        ApplyPlan plan = plan(resolved("3.9.9", null));
        file(idea.resolve("misc.xml"), "<project version=\"4\"><component name=\"Changed\"/></project>");
        Map<Path, String> before = snapshot();
        IOException ex = assertThrows(IOException.class, () -> ProjectApply.write(plan, () -> false));
        assertEquals(idea.resolve("misc.xml") + " changed after the check. Apply again.", ex.getMessage());
        assertEquals(before, snapshot());
    }

    @Test
    void writeBacksUpAndReplaces() throws IOException {
        String old = "<project version=\"4\"/>";
        file(idea.resolve("misc.xml"), old);
        ApplyPlan plan = plan(resolved(null, null));
        ProjectApply.write(plan, () -> false);
        assertEquals(old, Files.readString(idea.resolve("misc.xml.jkm-backup")));
        assertEquals(plan.files().get(idea.resolve("misc.xml")), Files.readString(idea.resolve("misc.xml")));
        for (Path p : plan.files().keySet()) {
            assertEquals(plan.files().get(p), Files.readString(p));
        }
        try (Stream<Path> walk = Files.walk(tmp)) {
            assertTrue(walk.noneMatch(p -> p.toString().endsWith(".part")));
        }
    }

    @Test
    void rollsBackWhenAWriteFails() throws IOException {
        Path a = tmp.resolve("out/a.xml");
        Path b = tmp.resolve("out/b.xml");
        Path blocker = tmp.resolve("blocker");
        Path c = blocker.resolve("c.xml");
        Path d = tmp.resolve("out/d.xml");
        file(a, "A0");
        Files.writeString(blocker, "i am a file");
        Map<Path, String> files = new LinkedHashMap<>();
        files.put(a, "A1");
        files.put(b, "B1");
        files.put(c, "C1");
        files.put(d, "D1");
        Map<Path, Optional<String>> originals = new LinkedHashMap<>();
        originals.put(a, Optional.of("A0"));
        originals.put(b, Optional.empty());
        originals.put(c, Optional.empty());
        originals.put(d, Optional.empty());
        IOException ex = assertThrows(IOException.class,
                () -> ProjectApply.write(new ApplyPlan(List.of(), files, originals), () -> false));
        assertTrue(ex.getMessage().contains(blocker.toString()), ex.getMessage());
        assertEquals("A0", Files.readString(a));
        assertFalse(Files.exists(b));
        assertFalse(Files.exists(d));
        assertFalse(Files.exists(Path.of(a + ".part")));
        assertFalse(Files.exists(Path.of(b + ".part")));
    }

    @Test
    void failedBackupLeavesFileUntouched() throws IOException {
        Path a = tmp.resolve("out/a.xml");
        file(a, "A1");
        file(Path.of(a + ".jkm-backup").resolve("keep.txt"), "x");
        Map<Path, String> files = new LinkedHashMap<>();
        files.put(a, "A2");
        IOException ex = assertThrows(IOException.class,
                () -> ProjectApply.write(new ApplyPlan(List.of(), files, Map.of(a, Optional.of("A1"))), () -> false));
        assertEquals(a + ".jkm-backup is a folder. Move it away, then apply again.", ex.getMessage());
        assertEquals("A1", Files.readString(a));
    }


    @Test
    void gradleNotInstalledIsSkipped() throws IOException {
        ApplyPlan plan = plan(resolved(null, "7.6"));
        assertTrue(plan.summary().contains("Gradle 7.6: skipped, not installed"), plan.summary().toString());
    }

    @Test
    void rollbackRemovesFoldersItCreated() throws IOException {
        Path a = tmp.resolve("out/a.xml");
        Path e = tmp.resolve("fresh/deep/e.xml");
        Path blocker = tmp.resolve("blocker");
        Path c = blocker.resolve("c.xml");
        file(a, "A0");
        Files.writeString(blocker, "i am a file");
        Map<Path, String> files = new LinkedHashMap<>();
        files.put(a, "A1");
        files.put(e, "E1");
        files.put(c, "C1");
        Map<Path, Optional<String>> originals = new LinkedHashMap<>();
        originals.put(a, Optional.of("A0"));
        originals.put(e, Optional.empty());
        originals.put(c, Optional.empty());
        assertThrows(IOException.class,
                () -> ProjectApply.write(new ApplyPlan(List.of(), files, originals), () -> false));
        assertFalse(Files.exists(tmp.resolve("fresh")));
        assertTrue(Files.exists(tmp.resolve("out")));
    }

    @Test
    void failedApplyKeepsEarlierBackup() throws IOException {
        Path a = tmp.resolve("out/a.xml");
        Path c = tmp.resolve("blocker").resolve("c.xml");
        file(a, "A1");
        file(Path.of(a + ".jkm-backup"), "A0");
        Files.writeString(tmp.resolve("blocker"), "i am a file");
        Map<Path, String> files = new LinkedHashMap<>();
        files.put(a, "A2");
        files.put(c, "C1");
        Map<Path, Optional<String>> originals = new LinkedHashMap<>();
        originals.put(a, Optional.of("A1"));
        originals.put(c, Optional.empty());
        assertThrows(IOException.class,
                () -> ProjectApply.write(new ApplyPlan(List.of(), files, originals), () -> false));
        assertEquals("A1", Files.readString(a));
        assertEquals("A0", Files.readString(Path.of(a + ".jkm-backup")));
        try (Stream<Path> walk = Files.walk(tmp)) {
            assertTrue(walk.noneMatch(p -> p.toString().endsWith(".jkm-backup.new")));
        }
    }

    @Test
    void successfulApplyReplacesBackup() throws IOException {
        Path a = tmp.resolve("out/a.xml");
        file(a, "A1");
        file(Path.of(a + ".jkm-backup"), "A0");
        Map<Path, String> files = new LinkedHashMap<>();
        files.put(a, "A2");
        ProjectApply.write(new ApplyPlan(List.of(), files, Map.of(a, Optional.of("A1"))), () -> false);
        assertEquals("A2", Files.readString(a));
        assertEquals("A1", Files.readString(Path.of(a + ".jkm-backup")));
        assertFalse(Files.exists(Path.of(a + ".jkm-backup.new")));
    }

    @Test
    void unreadableFileAtWriteIsNamed() throws IOException {
        Path a = tmp.resolve("out/a.xml");
        Files.createDirectories(a);
        Map<Path, String> files = new LinkedHashMap<>();
        files.put(a, "A1");
        IOException ex = assertThrows(IOException.class,
                () -> ProjectApply.write(new ApplyPlan(List.of(), files, Map.of(a, Optional.of("A0"))), () -> false));
        assertEquals("Can't read " + a + ": access denied", ex.getMessage());
    }

    @Test
    void parseErrorIsNotRepeated() throws IOException {
        file(idea.resolve("misc.xml"), "<project>");
        IOException ex = assertThrows(IOException.class, () -> plan(resolved(null, null)));
        assertTrue(ex.getMessage().startsWith("Can't read " + idea.resolve("misc.xml") + ": Not valid XML: "),
                ex.getMessage());
    }

    @Test
    void backupFolderStopsBeforeAnyWrite() throws IOException {
        Path a = tmp.resolve("out/a.xml");
        Path b = tmp.resolve("out/b.xml");
        file(a, "A1");
        file(Path.of(a + ".jkm-backup"), "A0");
        file(b, "B1");
        file(Path.of(b + ".jkm-backup").resolve("keep.txt"), "x");
        Map<Path, String> files = new LinkedHashMap<>();
        files.put(a, "A2");
        files.put(b, "B2");
        Map<Path, Optional<String>> originals = new LinkedHashMap<>();
        originals.put(a, Optional.of("A1"));
        originals.put(b, Optional.of("B1"));
        IOException ex = assertThrows(IOException.class,
                () -> ProjectApply.write(new ApplyPlan(List.of(), files, originals), () -> false));
        assertEquals(b + ".jkm-backup is a folder. Move it away, then apply again.", ex.getMessage());
        assertEquals("A1", Files.readString(a));
        assertEquals("A0", Files.readString(Path.of(a + ".jkm-backup")));
        assertEquals("B1", Files.readString(b));
    }

    @Test
    void leftoverNewBackupStopsBeforeAnyWrite() throws IOException {
        Path a = tmp.resolve("out/a.xml");
        file(a, "A1");
        file(Path.of(a + ".jkm-backup.new"), "A0");
        Map<Path, String> files = new LinkedHashMap<>();
        files.put(a, "A2");
        IOException ex = assertThrows(IOException.class,
                () -> ProjectApply.write(new ApplyPlan(List.of(), files, Map.of(a, Optional.of("A1"))), () -> false));
        assertEquals(a + ".jkm-backup.new is left from an apply that didn't finish and may hold your earlier file."
                + " Move it away, then apply again.", ex.getMessage());
        assertEquals("A1", Files.readString(a));
        assertEquals("A0", Files.readString(Path.of(a + ".jkm-backup.new")));
    }

    /** A plan entry that runs {@code before} and then fails, once the earlier files are already written. */
    private static Map<Path, String> failingAfter(Path written, String content, Path failing, Runnable before) {
        Set<Map.Entry<Path, String>> entries = new LinkedHashSet<>();
        entries.add(Map.entry(written, content));
        entries.add(new AbstractMap.SimpleEntry<>(failing, "x") {
            @Override
            public String getValue() {
                before.run();
                throw new IllegalStateException("disk full");
            }
        });
        return new AbstractMap<>() {
            @Override
            public Set<Map.Entry<Path, String>> entrySet() {
                return entries;
            }
        };
    }

    @Test
    void failedRestoreSaysWhereTheOriginalIs() throws IOException {
        Path a = tmp.resolve("out/a.xml");
        Path b = tmp.resolve("out/b.xml");
        file(a, "A1");
        Map<Path, String> files = failingAfter(a, "A2", b, () -> {
            try {
                Files.delete(a);
                file(a.resolve("keep.txt"), "x");
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });

        IOException ex = assertThrows(IOException.class, () -> ProjectApply.write(
                new ApplyPlan(List.of(), files, Map.of(a, Optional.of("A1"), b, Optional.empty())), () -> false));

        assertEquals("disk full\nCouldn't put back " + a + ". Your earlier version is in " + a + ".jkm-backup.new.",
                ex.getMessage());
        assertEquals("A1", Files.readString(Path.of(a + ".jkm-backup.new")));
    }

    @Test
    void successfulRestoreKeepsTheFirstError() throws IOException {
        Path a = tmp.resolve("out/a.xml");
        Path b = tmp.resolve("out/b.xml");
        file(a, "A1");
        Map<Path, String> files = failingAfter(a, "A2", b, () -> { });

        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> ProjectApply.write(
                new ApplyPlan(List.of(), files, Map.of(a, Optional.of("A1"), b, Optional.empty())), () -> false));

        assertEquals("disk full", ex.getMessage());
        assertEquals("A1", Files.readString(a));
        assertFalse(Files.exists(Path.of(a + ".jkm-backup.new")));
    }

    @Test
    void localGradleIsNotCalledTheWrapper() throws IOException {
        file(idea.resolve("gradle.xml"), LINKED.replace("<GradleProjectSettings>",
                "<GradleProjectSettings><option name=\"distributionType\" value=\"LOCAL\"/>"));

        ApplyPlan plan = plan(resolved(null, "8.10"));

        assertTrue(plan.summary().contains("Gradle: " + gradleHome + ", JVM temurin-17"), plan.summary().toString());
    }

    @Test
    void oneWrapperAmongLinkedProjectsIsMentioned() throws IOException {
        file(idea.resolve("gradle.xml"), LINKED.replace("<GradleProjectSettings>",
                "<GradleProjectSettings><option name=\"distributionType\" value=\"LOCAL\"/></GradleProjectSettings>"
                        + "<GradleProjectSettings><option name=\"distributionType\" value=\"DEFAULT_WRAPPED\"/>"));

        ApplyPlan plan = plan(resolved(null, "8.10"));

        assertTrue(plan.summary().contains("Gradle: " + gradleHome + " instead of the wrapper, JVM temurin-17"),
                plan.summary().toString());
    }

    @Test
    void readErrorsDoNotRepeatThePath() throws IOException {
        Path misc = idea.resolve("misc.xml");
        Files.createDirectories(misc);
        IOException folder = assertThrows(IOException.class, () -> plan(resolved(null, null)));
        assertEquals("Can't read " + misc + ": access denied", folder.getMessage());

        Files.delete(misc);
        Files.write(misc, new byte[] {'<', (byte) 0xFF, '>'});
        IOException encoding = assertThrows(IOException.class, () -> plan(resolved(null, null)));
        assertEquals("Can't read " + misc + ": not UTF-8 text", encoding.getMessage());
    }

    @Test
    void failedBackupPromotionRestoresEveryFile() throws IOException {
        Path a = tmp.resolve("out/a.xml");
        Path b = tmp.resolve("out/b.xml");
        file(a, "A1");
        file(b, "B1");
        Set<Map.Entry<Path, String>> entries = new LinkedHashSet<>();
        entries.add(Map.entry(a, "A2"));
        entries.add(new AbstractMap.SimpleEntry<>(b, "B2") {
            @Override
            public String getValue() {
                try {
                    file(Path.of(b + ".jkm-backup").resolve("keep.txt"), "x");
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
                return super.getValue();
            }
        });
        Map<Path, String> files = new AbstractMap<>() {
            @Override
            public Set<Map.Entry<Path, String>> entrySet() {
                return entries;
            }
        };

        assertThrows(IOException.class, () -> ProjectApply.write(
                new ApplyPlan(List.of(), files, Map.of(a, Optional.of("A1"), b, Optional.of("B1"))), () -> false));

        assertEquals("A1", Files.readString(a));
        assertEquals("B1", Files.readString(b));
        assertFalse(Files.exists(Path.of(b + ".jkm-backup.new")));
    }
}
