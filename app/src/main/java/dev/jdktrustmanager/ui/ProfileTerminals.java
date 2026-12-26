package dev.jdktrustmanager.ui;

import dev.jdktrustmanager.model.Profile;
import dev.jdktrustmanager.profiles.ProfileResolver;
import dev.jdktrustmanager.profiles.ProfileScripts;
import dev.jdktrustmanager.profiles.ProfileStore;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** Keeps {@code <root>\profiles} in step with the saved profiles and opens a profile's terminal. Runs its disk work on {@code worker}. */
final class ProfileTerminals {

    private final Path root;
    private final ProfileStore store;
    private final TerminalLauncher launcher;
    private final Executor worker;

    ProfileTerminals(Path root, ProfileStore store, TerminalLauncher launcher, Executor worker) {
        this.root = root;
        this.store = store;
        this.launcher = launcher;
        this.worker = worker;
    }

    /** Rewrites every script and drops the app's scripts of deleted profiles. Does nothing when the profiles can't be read. */
    void sync() {
        worker.execute(() -> {
            List<Profile> profiles;
            try {
                profiles = store.read();
            } catch (IOException | RuntimeException ex) {
                return;
            }
            try {
                ProfileScripts.sync(root, profiles);
            } catch (IOException ex) {
                // The next change syncs again; opening a terminal reports its own file's problem.
            }
        });
    }

    /**
     * Rewrites the script of the profile saved under {@code shown}'s name, then opens it: the caller's copy can be older
     * than the last edit. {@code status} is called on the worker thread.
     */
    void open(Profile shown, Consumer<String> status) {
        worker.execute(() -> {
            try {
                List<Profile> saved = store.read();
                Profile profile = saved.stream().filter(item -> item.name().equalsIgnoreCase(shown.name())).findFirst()
                        .orElseThrow(() -> new IOException("The profile " + shown.name() + " no longer exists."));
                Path script = ProfileScripts.write(root, saved, profile);
                launcher.open(script);
                List<String> missing = ProfileActivator.labels(ProfileResolver.resolve(profile, root).missing());
                status.accept("Opened a terminal for " + profile.name() + "."
                        + (missing.isEmpty() ? "" : " Not installed: " + String.join(", ", missing) + "."));
            } catch (IOException | RuntimeException ex) {
                status.accept(ex.getMessage());
            }
        });
    }
}
