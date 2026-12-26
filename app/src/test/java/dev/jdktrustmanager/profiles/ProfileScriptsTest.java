package dev.jdktrustmanager.profiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.jdktrustmanager.model.JdkRef;
import dev.jdktrustmanager.model.Profile;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProfileScriptsTest {

    @TempDir
    Path root;

    private static Profile profile(String name) {
        return new Profile(name, new JdkRef("temurin", 8), "3.3.9", null, null);
    }

    private Path script(String fileName) {
        return root.resolve("profiles").resolve(fileName + ".cmd");
    }

    @Test
    void writeCreatesFolderAndScript() throws IOException {
        Profile release = profile("Release 4.2");

        Path written = ProfileScripts.write(root, List.of(release), release);

        assertEquals(script("Release 4.2"), written);
        assertEquals(ProfileScript.text(ProfileResolver.resolve(release, root)), Files.readString(written, StandardCharsets.UTF_8));
    }

    @Test
    void syncDeletesScriptsOfRemovedProfiles() throws IOException {
        ProfileScripts.sync(root, List.of(profile("A"), profile("B")));
        ProfileScripts.sync(root, List.of(profile("A")));

        assertTrue(Files.exists(script("A")));
        assertFalse(Files.exists(script("B")));
    }

    @Test
    void userFilesAreLeftAlone() throws IOException {
        Files.createDirectories(root.resolve("profiles"));
        String own = "@echo off\r\necho hi\r\n";
        Files.writeString(script("mine"), own);
        Files.writeString(script("A"), own);

        ProfileScripts.sync(root, List.of());
        IOException refused = assertThrows(IOException.class, () -> ProfileScripts.write(root, List.of(profile("A")), profile("A")));

        assertEquals(own, Files.readString(script("mine")));
        assertEquals(own, Files.readString(script("A")));
        assertEquals("A.cmd wasn't written by JDK Trust Manager, so it was left alone. Rename or remove it.", refused.getMessage());
    }

    @Test
    void syncWritesOthersWhenOneIsBlocked() throws IOException {
        Files.createDirectories(root.resolve("profiles"));
        Files.writeString(script("A"), "@echo off\r\n");

        assertThrows(IOException.class, () -> ProfileScripts.sync(root, List.of(profile("A"), profile("B"))));

        assertTrue(Files.exists(script("B")));
        assertEquals("@echo off\r\n", Files.readString(script("A")));
    }

    @Test
    void noPartFilesLeft() throws IOException {
        ProfileScripts.sync(root, List.of(profile("A"), profile("B")));

        try (Stream<Path> files = Files.list(root.resolve("profiles"))) {
            assertTrue(files.noneMatch(file -> file.getFileName().toString().endsWith(".part")));
        }
    }

    private String owner(String fileName) throws IOException {
        return Files.readAllLines(script(fileName), StandardCharsets.UTF_8).get(1);
    }

    @Test
    void deletingAProfileKeepsTheOthersFileNames() throws IOException {
        ProfileScripts.sync(root, List.of(profile("a/b"), profile("a:b"), profile("A_B")));
        assertEquals(ProfileScript.header("a:b"), owner("a_b (2)"));
        assertEquals(ProfileScript.header("A_B"), owner("A_B (3)"));

        ProfileScripts.sync(root, List.of(profile("a:b"), profile("A_B")));

        assertFalse(Files.exists(script("a_b")));
        assertEquals(ProfileScript.header("a:b"), owner("a_b (2)"));
        assertEquals(ProfileScript.header("A_B"), owner("A_B (3)"));
    }

    @Test
    void aNewProfileDoesNotTakeAnotherOnesFile() throws IOException {
        ProfileScripts.sync(root, List.of(profile("a:b")));

        Path written = ProfileScripts.write(root, List.of(profile("a/b"), profile("a:b")), profile("a/b"));

        assertEquals(script("a_b (2)"), written);
        assertEquals(ProfileScript.header("a:b"), owner("a_b"));
    }
}
