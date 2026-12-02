package dev.jdktrustmanager.ui;

import dev.jdktrustmanager.buildtools.BuildTool;
import dev.jdktrustmanager.buildtools.BuildTools;
import dev.jdktrustmanager.buildtools.Ivy;
import dev.jdktrustmanager.buildtools.IvyInstaller;
import dev.jdktrustmanager.buildtools.IvyInstaller.IvyJar;
import dev.jdktrustmanager.buildtools.ToolAdopter;
import dev.jdktrustmanager.buildtools.ToolLayout;
import dev.jdktrustmanager.env.EnvironmentPlan;
import dev.jdktrustmanager.env.RegistryEnvironment;
import dev.jdktrustmanager.env.UserPathWriter;
import dev.jdktrustmanager.install.WorkQueue;
import dev.jdktrustmanager.model.ToolInstallation;
import dev.jdktrustmanager.model.ToolInstallations;
import dev.jdktrustmanager.model.Profile;
import dev.jdktrustmanager.model.Settings;
import dev.jdktrustmanager.model.Verification;
import java.nio.file.Path;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

/** Installed versions of one tool: which is on PATH, pin, adopt, remove. */
final class ToolInstalledPane extends BorderPane {

    private final BuildTool tool;
    private final ToolContext context;
    private final Runnable changed;
    private final ListView<ToolInstallation> list = new ListView<>();
    private final Label status = new Label();
    private final Button setToPath = new Button("Set to path");
    private final Button pin = new Button("Pin");
    private final Button remove = new Button("Remove");
    private final Button installIvy = new Button("Install Ivy…");
    private final Button removeIvy = new Button("Remove Ivy");
    private Map<String, List<IvyJar>> ivy = Map.of();
    private final ExecutorService lookup = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "jkm-tool-installed");
        thread.setDaemon(true);
        return thread;
    });

    ToolInstalledPane(BuildTool tool, ToolContext context, Runnable changed) {
        this.tool = tool;
        this.context = context;
        this.changed = changed;
        Button refresh = new Button("Refresh");
        Button adopt = new Button("Adopt…");
        status.setWrapText(true);
        list.setPlaceholder(new Label("No " + tool.displayName() + " versions installed. Install one from Versions, or Adopt an existing one."));
        list.setCellFactory(view -> new ListCell<>() {
            @Override
            protected void updateItem(ToolInstallation row, boolean empty) {
                super.updateItem(row, empty);
                setText(empty || row == null ? null : label(row, ivy.getOrDefault(row.path(), List.of())));
            }
        });
        list.getSelectionModel().selectedItemProperty().addListener((obs, old, row) -> enableFor(row));
        refresh.setOnAction(event -> refresh());
        setToPath.setOnAction(event -> selected(this::setToPath));
        adopt.setOnAction(event -> adopt());
        pin.setOnAction(event -> selected(this::togglePin));
        remove.setOnAction(event -> selected(this::remove));
        installIvy.setOnAction(event -> selected(this::installIvy));
        removeIvy.setOnAction(event -> selected(this::removeIvy));
        HBox actions = new HBox(Spacing.GAP, refresh, setToPath, adopt, pin, remove);
        if (tool == BuildTools.ANT) {
            actions.getChildren().addAll(installIvy, removeIvy);
        }
        actions.setAlignment(Pos.CENTER_LEFT);
        setTop(new VBox(Spacing.GAP, actions, status));
        setCenter(list);
        Spacing.page(this);
        enableFor(null);
        refresh();
    }

    static String label(ToolInstallation row) {
        return label(row, List.of());
    }

    static String label(ToolInstallation row, List<IvyJar> ivyJars) {
        StringBuilder text = new StringBuilder(row.version()).append("   ").append(row.path());
        if (row.active()) {
            text.append("   [on PATH]");
        }
        if (row.pinned()) {
            text.append("   [pinned]");
        }
        if (!ivyJars.isEmpty()) {
            text.append("   ").append(ivyTag(ivyJars));
        }
        text.append("   [").append(verification(row.verification())).append(']');
        return text.toString();
    }

    private static String verification(Verification verification) {
        return switch (verification) {
            case SIGNATURE -> "signature";
            case SHA512 -> "SHA-512";
            case SHA256 -> "SHA-256";
            case SHA1, MD5 -> "weak checksum";
            case NONE -> "adopted";
            case UNRECORDED -> "unrecorded";
        };
    }

    void refresh() {
        lookup.execute(() -> {
            try {
                List<ToolInstallation> rows = context.tools(tool);
                Map<String, List<IvyJar>> found = new HashMap<>();
                if (tool == BuildTools.ANT) {
                    for (ToolInstallation row : rows) {
                        found.put(row.path(), detectIvy(row));
                    }
                }
                Platform.runLater(() -> {
                    ivy = found;
                    ToolInstallation before = list.getSelectionModel().getSelectedItem();
                    list.getItems().setAll(rows);
                    if (before != null) {
                        rows.stream().filter(row -> row.path().equals(before.path())).findFirst()
                                .ifPresent(row -> list.getSelectionModel().select(row));
                    }
                    enableFor(list.getSelectionModel().getSelectedItem());
                });
            } catch (Exception ex) {
                Platform.runLater(() -> status.setText(ex.getMessage()));
            }
        });
    }

    private void enableFor(ToolInstallation row) {
        setToPath.setDisable(row == null || row.active());
        pin.setDisable(row == null);
        pin.setText(row != null && row.pinned() ? "Unpin" : "Pin");
        remove.setDisable(row == null || row.active() || row.pinned());
        installIvy.setDisable(row == null || row.pinned());
        removeIvy.setDisable(row == null || row.pinned() || ivy.getOrDefault(row.path(), List.of()).isEmpty());
    }

    private static List<IvyJar> detectIvy(ToolInstallation row) {
        try {
            return IvyInstaller.detect(Path.of(row.path()));
        } catch (IOException | RuntimeException ex) {
            return List.of();
        }
    }

    static final String NO_VERSIONS = "No Ivy versions to offer. Turn on pre-releases in Options, or try again later.";

    /** True when the picked version is already there and other Ivy jars are too: a half-finished replacement. */
    static boolean finishesReplace(List<IvyJar> jars, String version) {
        return alreadyInstalled(jars, version) && !otherJarNames(jars, version).isEmpty();
    }

    /** File names of the Ivy jars that are not the picked version. */
    static List<String> otherJarNames(List<IvyJar> jars, String keep) {
        return jars.stream()
                .filter(jar -> jar.versionOrNull() == null || !jar.versionOrNull().equalsIgnoreCase(keep))
                .map(jar -> jar.path().getFileName().toString())
                .toList();
    }

    /** The row's Ivy tag: every detected version in order, {@code ?} for an unknown one among several. */
    static String ivyTag(List<IvyJar> jars) {
        if (jars.size() == 1) {
            String version = jars.get(0).versionOrNull();
            return version == null ? "[Ivy]" : "[Ivy " + version + "]";
        }
        return "[Ivy " + jars.stream().map(jar -> jar.versionOrNull() == null ? "?" : jar.versionOrNull())
                .collect(java.util.stream.Collectors.joining(", ")) + "]";
    }

    /** The refusal for changing Ivy in a pinned Ant, or null. */
    static String pinnedRefusal(ToolInstallation row) {
        return row.pinned() ? "Ant " + row.version() + " is pinned. Unpin it first." : null;
    }

    /** True when {@code version} is already one of the Ivy jars' versions (ignoring case). */
    static boolean alreadyInstalled(List<IvyJar> jars, String version) {
        return jars.stream().anyMatch(jar -> jar.versionOrNull() != null && jar.versionOrNull().equalsIgnoreCase(version));
    }

    /** The current row for {@code row}'s path (it may have been pinned since the click), else {@code row}. */
    private ToolInstallation fresh(ToolInstallation row) throws Exception {
        return context.tools(tool).stream().filter(item -> item.path().equals(row.path())).findFirst().orElse(row);
    }

    private void installIvy(ToolInstallation row) {
        String refusal = pinnedRefusal(row);
        if (refusal != null) {
            status.setText(refusal);
            return;
        }
        status.setText("Looking up Ivy versions…");
        lookup.execute(() -> {
            try {
                Settings settings = context.settings().get();
                List<Profile> profiles;
                try {
                    profiles = context.profiles().read();
                } catch (IOException ex) {
                    profiles = List.of();
                }
                Ivy.Target target = Ivy.target(profiles, row.version());
                List<String> versions;
                boolean stale;
                try {
                    var load = context.ivyCatalog().versions(settings.catalogMaxAgeHours(), false);
                    versions = offered(load.value(), settings.showBuildToolPreReleases());
                    stale = load.stale();
                    if (versions.isEmpty() && !stale) {
                        // The saved list may be out of date; look once more before giving up.
                        load = context.ivyCatalog().versions(settings.catalogMaxAgeHours(), true);
                        versions = offered(load.value(), settings.showBuildToolPreReleases());
                        stale = load.stale();
                    }
                } catch (IOException ex) {
                    Platform.runLater(() -> status.setText("Couldn't load the Ivy version list: " + ex.getMessage() + " Nothing was installed."));
                    return;
                }
                if (versions.isEmpty()) {
                    Platform.runLater(() -> status.setText(NO_VERSIONS));
                    return;
                }
                String note = stale ? "Using the saved Ivy version list: the archive couldn't be reached." : "";
                List<String> offeredVersions = versions;
                String suggested = Ivy.suggest(versions, target.java()).orElse(null);
                List<IvyJar> existing = detectIvy(row);
                Platform.runLater(() -> chooseIvy(row, target, offeredVersions, suggested, existing, note));
            } catch (RuntimeException ex) {
                Platform.runLater(() -> status.setText(ex.getMessage()));
            }
        });
    }

    private static List<String> offered(List<String> all, boolean preReleases) {
        return all.stream()
                .filter(version -> preReleases || !dev.jdktrustmanager.model.ToolVersions.isPreRelease(version))
                .toList();
    }

    private void finishReplace(ToolInstallation row, String version, List<IvyJar> existing) {
        if (!ConfirmDialog.confirm(this, Confirmations.finishIvyReplace(row.version(), version, otherJarNames(existing, version)))) {
            return;
        }
        submit(WorkQueue.Kind.UNINSTALL, progress -> {
            ToolInstallation current = fresh(row);
            String pinned = pinnedRefusal(current);
            if (pinned != null) {
                throw new IOException(pinned);
            }
            context.ivyInstaller().removeOthers(current, version, context.root());
            return "Ivy " + version + " is now the only Ivy in Ant " + row.version();
        });
    }

    private void chooseIvy(ToolInstallation row, Ivy.Target target, List<String> versions, String suggested,
            List<IvyJar> existing, String note) {
        status.setText(note);
        IvyDialog.choose(this, row.version(), target, versions, suggested).ifPresent(version -> {
            if (finishesReplace(existing, version)) {
                finishReplace(row, version, existing);
                return;
            }
            if (alreadyInstalled(existing, version)) {
                status.setText("Ivy " + version + " is already in Ant " + row.version());
                return;
            }
            int minimum = Ivy.minimumJava(version);
            String warning = minimum > target.java()
                    ? "Ivy " + version + " needs Java " + Ivy.javaName(minimum) + " (" + target.reason() + ")."
                    : null;
            List<String> replaced = existing.stream().map(jar -> jar.path().getFileName().toString()).toList();
            if (!ConfirmDialog.confirm(this, Confirmations.installIvy(row.version(), version, row.path(), warning, replaced))) {
                return;
            }
            submit(WorkQueue.Kind.INSTALL, progress -> {
                progress.state(WorkQueue.State.DOWNLOADING);
                ToolInstallation current = fresh(row);
                String pinned = pinnedRefusal(current);
                if (pinned != null) {
                    throw new IOException(pinned);
                }
                var outcome = context.ivyInstaller().install(current, version, context.root(),
                        ToolVersionsPane.adapter(progress, context.queue()));
                return "Installed Ivy " + version + " in Ant " + row.version()
                        + (outcome.used().weak() ? ". Weak checksum: " + outcome.message() : "");
            });
        });
    }

    private void removeIvy(ToolInstallation row) {
        String refusal = pinnedRefusal(row);
        if (refusal != null) {
            status.setText(refusal);
            return;
        }
        List<String> jars = ivy.getOrDefault(row.path(), List.of()).stream().map(jar -> jar.path().getFileName().toString()).toList();
        if (jars.isEmpty()) {
            status.setText("Ant " + row.version() + " has no Ivy");
            return;
        }
        if (!ConfirmDialog.confirm(this, Confirmations.removeIvy(row.version(), jars))) {
            return;
        }
        submit(WorkQueue.Kind.UNINSTALL, progress -> {
            ToolInstallation current = fresh(row);
            String pinned = pinnedRefusal(current);
            if (pinned != null) {
                throw new IOException(pinned);
            }
            context.ivyInstaller().remove(current, context.root());
            return "Removed Ivy from Ant " + row.version();
        });
    }

    private void selected(java.util.function.Consumer<ToolInstallation> action) {
        ToolInstallation row = list.getSelectionModel().getSelectedItem();
        if (row == null) {
            status.setText("Select a version");
            return;
        }
        action.accept(row);
    }

    private void setToPath(ToolInstallation row) {
        if (!ConfirmDialog.confirm(this, Confirmations.setToolPath(tool.displayName(), row.version(),
                context.javaWarning(tool, row.version())))) {
            return;
        }
        submit(WorkQueue.Kind.ADOPT, progress -> {
            UserPathWriter.live().write(current -> EnvironmentPlan.forTool(current, context.root().toString(), tool, row.path(), List.of()));
            context.update(all -> ToolInstallations.markActive(all, tool.tool(), row.path()));
            return tool.displayName() + " " + row.version() + " is on PATH. Open a new terminal to use it.";
        });
    }

    private void togglePin(ToolInstallation row) {
        boolean pinned = !row.pinned();
        submit(WorkQueue.Kind.ADOPT, progress -> {
            context.update(all -> ToolInstallations.withPinned(all, row.path(), pinned));
            return (pinned ? "Pinned " : "Unpinned ") + tool.displayName() + " " + row.version();
        });
    }

    private void remove(ToolInstallation row) {
        if (!ConfirmDialog.confirm(this, Confirmations.removeTool(tool.displayName(), row.version(), row.path()))) {
            return;
        }
        submit(WorkQueue.Kind.UNINSTALL, progress -> {
            context.installer().uninstall(row, context.root());
            context.remove(row);
            return "Removed " + tool.displayName() + " " + row.version();
        });
    }

    private void adopt() {
        status.setText("Looking for existing " + tool.displayName() + " installs…");
        lookup.execute(() -> {
            try {
                Map<String, String> user = RegistryEnvironment.queryAll(RegistryEnvironment.USER);
                Map<String, String> machine = RegistryEnvironment.queryAll(RegistryEnvironment.MACHINE);
                Map<String, String> variables = ToolContext.variables();
                List<Path> found = ToolAdopter.candidates(tool, variables, ToolContext.combinedPath(user, machine),
                        ToolAdopter.defaultRoots(tool, System.getenv()));
                Platform.runLater(() -> chooseAndAdopt(found));
            } catch (Exception ex) {
                Platform.runLater(() -> status.setText(ex.getMessage()));
            }
        });
    }

    private void chooseAndAdopt(List<Path> found) {
        if (found.isEmpty()) {
            status.setText("No other " + tool.displayName() + " installs were found.");
            return;
        }
        status.setText("");
        ChoiceDialog<Path> dialog = new ChoiceDialog<>(found.get(0), found);
        dialog.setTitle("Adopt " + tool.displayName());
        dialog.setHeaderText("Copy an existing " + tool.displayName() + " install into " + ToolLayout.folder(context.root()));
        dialog.setContentText("Install");
        if (getScene() != null) {
            dialog.initOwner(getScene().getWindow());
        }
        dialog.showAndWait().ifPresent(home -> {
            String version = ToolAdopter.versionOf(tool, home).orElse(null);
            if (version == null) {
                status.setText("Couldn't tell which " + tool.displayName() + " version " + home + " is.");
                return;
            }
            Path destination = ToolLayout.destination(context.root(), tool, version);
            if (!ConfirmDialog.confirm(this, Confirmations.adopt(home.toString(), destination.toString(), false))) {
                return;
            }
            submit(WorkQueue.Kind.ADOPT, progress -> {
                ToolInstallation row = context.adopter().adopt(tool, home, context.root());
                context.save(row);
                return "Adopted " + tool.displayName() + " " + row.version() + " into " + row.path();
            });
        });
    }

    @FunctionalInterface
    private interface Step {
        String run(WorkQueue.Progress progress) throws Exception;
    }

    private void submit(WorkQueue.Kind kind, Step step) {
        context.queue().submit(new WorkQueue.Job() {
            @Override
            public WorkQueue.Kind kind() {
                return kind;
            }

            @Override
            public void run(WorkQueue.Progress progress) throws Exception {
                try {
                    String message = step.run(progress);
                    progress.log(message);
                    Platform.runLater(() -> {
                        status.setText(message);
                        changed.run();
                    });
                } catch (Exception ex) {
                    Platform.runLater(() -> {
                        status.setText(ex.getMessage());
                        changed.run();
                    });
                    throw ex;
                }
            }
        });
    }
}
