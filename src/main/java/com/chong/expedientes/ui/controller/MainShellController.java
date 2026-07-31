package com.chong.expedientes.ui.controller;

import com.chong.expedientes.application.DocumentLibrary;
import com.chong.expedientes.config.AppPaths;
import com.chong.expedientes.infrastructure.ocr.TesseractCliOcrEngine;
import com.chong.expedientes.infrastructure.pdf.DocumentTextService;
import com.chong.expedientes.infrastructure.pdf.PdfPageTextExtractor;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;

import java.io.IOException;
import java.util.List;

public class MainShellController {

    @FXML private StackPane contentPane;
    @FXML private Button searchNavButton;
    @FXML private Button organizeNavButton;
    @FXML private Button importNavButton;
    @FXML private Label shellStatusLabel;
    @FXML private Label ocrStatusLabel;

    private Node searchView;
    private Node organizeView;
    private Node importView;
    private SearchController searchController;
    private OrganizeController organizeController;

    @FXML
    private void initialize() throws IOException {
        TesseractCliOcrEngine ocrEngine = new TesseractCliOcrEngine();
        DocumentLibrary library = DocumentLibrary.getInstance();
        library.configure(new DocumentTextService(new PdfPageTextExtractor(), ocrEngine));

        int restored = 0;
        String persistenceNote = "";
        try {
            AppPaths.ensureDataDirectory();
            restored = library.openPersistence(AppPaths.databaseFile());
            persistenceNote = restored > 0
                    ? "\n" + restored + " doc(s) in local library"
                    : "\nLocal library ready";
        } catch (RuntimeException | IOException exception) {
            persistenceNote = "\nPersistence unavailable";
        }
        ocrStatusLabel.setText(ocrEngine.availabilityMessage() + persistenceNote);

        FXMLLoader searchLoader = new FXMLLoader(getClass().getResource("/fxml/search-view.fxml"));
        searchView = searchLoader.load();
        searchController = searchLoader.getController();
        searchController.setStatusListener(this::setStatus);

        FXMLLoader organizeLoader = new FXMLLoader(getClass().getResource("/fxml/organize-view.fxml"));
        organizeView = organizeLoader.load();
        organizeController = organizeLoader.getController();
        organizeController.setStatusListener(this::setStatus);

        FXMLLoader importLoader = new FXMLLoader(getClass().getResource("/fxml/import-view.fxml"));
        importView = importLoader.load();
        ImportController importController = importLoader.getController();
        importController.setStatusListener(this::setStatus);
        importController.setOnLibraryChanged(() -> {
            searchController.refreshLibrarySummary();
            organizeController.refreshStatus();
        });
        importController.restoreFromLibrary();

        showImport();
        if (restored > 0) {
            setStatus("Ready · " + restored + " document(s) restored · " + ocrEngine.availabilityMessage());
        } else {
            setStatus("Ready · " + ocrEngine.availabilityMessage());
        }
    }

    @FXML
    private void showSearch() {
        contentPane.getChildren().setAll(searchView);
        searchController.refreshLibrarySummary();
        setNavActive(searchNavButton);
        setStatus("Search across indexed documents");
    }

    @FXML
    private void showOrganize() {
        contentPane.getChildren().setAll(organizeView);
        organizeController.refreshStatus();
        setNavActive(organizeNavButton);
        setStatus("Organize with instruction · originals untouched");
    }

    @FXML
    private void showImport() {
        contentPane.getChildren().setAll(importView);
        setNavActive(importNavButton);
        setStatus("Import PDFs to analyze and index them");
    }

    private void setNavActive(Button active) {
        for (Button button : List.of(searchNavButton, organizeNavButton, importNavButton)) {
            button.getStyleClass().remove("nav-button-active");
        }
        if (!active.getStyleClass().contains("nav-button-active")) {
            active.getStyleClass().add("nav-button-active");
        }
    }

    private void setStatus(String message) {
        shellStatusLabel.setText(message);
    }
}
