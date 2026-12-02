package dev.jdktrustmanager.ui;

import dev.jdktrustmanager.buildtools.Ivy;
import java.util.List;
import java.util.Optional;
import javafx.scene.Node;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.layout.VBox;

/** Picks an Ivy version for one Ant: every release with its Java need, the suggested one preselected. */
final class IvyDialog {

    private IvyDialog() {
    }

    /** The chosen Ivy version, or empty when the user cancels. {@code suggested} may be null: then nothing is preselected. */
    static Optional<String> choose(Node owner, String antVersion, Ivy.Target target, List<String> versions, String suggested) {
        Dialog<String> dialog = new Dialog<>();
        dialog.setTitle("Install Ivy");
        dialog.setHeaderText("Choose the Ivy version for Ant " + antVersion);
        if (owner != null && owner.getScene() != null) {
            dialog.initOwner(owner.getScene().getWindow());
        }
        ListView<String> list = new ListView<>();
        list.getItems().setAll(versions);
        list.setPrefHeight(280);
        list.setCellFactory(view -> new ListCell<>() {
            @Override
            protected void updateItem(String version, boolean empty) {
                super.updateItem(version, empty);
                setText(empty || version == null ? null : Ivy.rowLabel(version, target)
                        + (version.equals(suggested) ? "   suggested" : ""));
            }
        });
        if (suggested != null) {
            list.getSelectionModel().select(suggested);
            list.scrollTo(suggested);
        }
        Label hint = new Label("Versions that need a newer Java than " + Ivy.javaName(target.java()) + " can still be chosen.");
        hint.setWrapText(true);
        VBox content = new VBox(Spacing.GAP, list, hint);
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        var ok = dialog.getDialogPane().lookupButton(ButtonType.OK);
        ok.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
        dialog.setResultConverter(button -> button == ButtonType.OK ? list.getSelectionModel().getSelectedItem() : null);
        return dialog.showAndWait();
    }
}
