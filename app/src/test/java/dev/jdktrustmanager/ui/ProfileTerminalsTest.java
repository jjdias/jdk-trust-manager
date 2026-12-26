package dev.jdktrustmanager.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.jdktrustmanager.model.JdkRef;
import dev.jdktrustmanager.model.Profile;
import dev.jdktrustmanager.persist.JsonStores;
import dev.jdktrustmanager.profiles.ProfileScript;
import dev.jdktrustmanager.profiles.ProfileStore;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProfileTerminalsTest {

    @TempDir
    Path root;

    @TempDir
    Path state;

    private final List<Path> launched = new ArrayList<>();
    private final List<Boolean> existedAtLaunch = new ArrayList<>();
    private final List<String> statuses = new ArrayList<>();

    private final Profile release = new Profile("Release 4.2", new JdkRef("temurin", 8), "3.3.9", "1.9.16", null);
    private final Profile main = new Profile("Main", new JdkRef("temurin", 21), null, null, "8.10.2");

    private ProfileStore store() {
        return new ProfileStore(new JsonStores(), state.resolve("profiles.json"));
    }

    private ProfileTerminals terminals(TerminalLauncher launcher) {
        return new ProfileTerminals(root, store(), launcher, Runnable::run);
    }

    private TerminalLauncher recording() {
        return script -> {
            launched.add(script);
            existedAtLaunch.add(Files.exists(script));
        };
    }

    @Test
    void commandStartsANewConsoleInTheUserFolder() {
        ProcessBuilder builder = TerminalLauncher.builder(Path.of("C:\\Java\\profiles\\Release 4.2.cmd"));

        assertEquals(List.of("cmd.exe", "/c", "start", "", "C:\\Java\\profiles\\Release 4.2.cmd"), builder.command());
        assertEquals(new java.io.File(System.getProperty("user.home")), builder.directory());
        assertEquals(ProcessBuilder.Redirect.DISCARD, builder.redirectOutput());
        assertEquals(ProcessBuilder.Redirect.DISCARD, builder.redirectError());
    }

    @Test
    void openWritesThenLaunches() throws IOException {
        ProfileStore store = store();
        store.save(store.read(), release, null);

        terminals(recording()).open(release, statuses::add);

        assertEquals(List.of(root.resolve("profiles").resolve("Release 4.2.cmd")), launched);
        assertEquals(List.of(true), existedAtLaunch);
        assertEquals(List.of("Opened a terminal for Release 4.2. Not installed: temurin 8, Maven 3.3.9, Ant 1.9.16."), statuses);
    }

    @Test
    void openReportsFailure() throws IOException {
        ProfileStore store = store();
        store.save(store.read(), release, null);

        terminals(script -> {
            throw new IOException("no cmd");
        }).open(release, statuses::add);

        assertEquals(List.of("no cmd"), statuses);
    }

    @Test
    void syncSkippedWhenStoreFails() throws IOException {
        Path old = root.resolve("profiles").resolve("old.cmd");
        Files.createDirectories(old.getParent());
        Files.writeString(old, "@echo off\r\n" + ProfileScript.MARKER + " for the profile old.\r\n");
        Files.writeString(state.resolve("profiles.json"), "{not json");

        terminals(recording()).sync();

        assertTrue(Files.exists(old));
    }

    @Test
    void syncWritesEveryProfile() throws IOException {
        ProfileStore store = store();
        store.save(store.save(store.read(), release, null), main, null);

        terminals(recording()).sync();

        assertTrue(Files.exists(root.resolve("profiles").resolve("Release 4.2.cmd")));
        assertTrue(Files.exists(root.resolve("profiles").resolve("Main.cmd")));
    }

    @Test
    void openUsesTheSavedProfileNotTheOneInTheMenu() throws IOException {
        ProfileStore store = store();
        store.save(store.read(), release, null);
        Profile edited = new Profile("Release 4.2", new JdkRef("temurin", 11), null, null, null);
        store.save(store.read(), edited, "Release 4.2");

        terminals(recording()).open(release, statuses::add);

        assertTrue(Files.readString(launched.get(0)).contains("temurin-11"));
        assertEquals(List.of("Opened a terminal for Release 4.2. Not installed: temurin 11."), statuses);
    }

    @Test
    void openRefusesADeletedProfile() {
        terminals(recording()).open(release, statuses::add);

        assertEquals(List.of(), launched);
        assertEquals(List.of("The profile Release 4.2 no longer exists."), statuses);
        assertTrue(Files.notExists(root.resolve("profiles")));
    }
}
