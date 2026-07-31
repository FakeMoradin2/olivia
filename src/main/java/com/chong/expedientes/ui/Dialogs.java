package com.chong.expedientes.ui;

import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.stage.Modality;
import javafx.stage.Window;

/**
 * Diálogos anclados a la ventana de la app (evita saltar al escritorio en pantalla completa).
 */
public final class Dialogs {

    private Dialogs() {
    }

    public static void error(Node node, String header, String content) {
        show(node, Alert.AlertType.ERROR, header, content);
    }

    public static void warning(Node node, String header, String content) {
        show(node, Alert.AlertType.WARNING, header, content);
    }

    public static void info(Node node, String header, String content) {
        show(node, Alert.AlertType.INFORMATION, header, content);
    }

    public static void show(Node node, Alert.AlertType type, String header, String content) {
        Alert alert = new Alert(type, content == null ? "" : content, ButtonType.OK);
        alert.setTitle("Oliv.ia");
        alert.setHeaderText(header);
        attachOwner(alert, node);
        alert.showAndWait();
    }

    public static void attachOwner(Alert alert, Node node) {
        Window owner = resolveWindow(node);
        if (owner != null) {
            alert.initOwner(owner);
            alert.initModality(Modality.WINDOW_MODAL);
        }
    }

    public static Window resolveWindow(Node node) {
        if (node == null) {
            return null;
        }
        if (node.getScene() != null && node.getScene().getWindow() != null) {
            return node.getScene().getWindow();
        }
        return Window.getWindows().stream()
                .filter(Window::isShowing)
                .findFirst()
                .orElse(null);
    }
}
