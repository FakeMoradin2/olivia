package com.chong.expedientes.ui.controller;

import com.chong.expedientes.application.DocumentLibrary;
import com.chong.expedientes.domain.model.SearchHit;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

public class SearchController {

    private final DocumentLibrary library = DocumentLibrary.getInstance();
    private final ObservableList<SearchHit> results = FXCollections.observableArrayList();

    private Consumer<String> statusListener = message -> {
    };

    @FXML private TextField queryField;
    @FXML private TableView<SearchHit> resultsTable;
    @FXML private TableColumn<SearchHit, String> fileColumn;
    @FXML private TableColumn<SearchHit, String> pageColumn;
    @FXML private TableColumn<SearchHit, String> snippetColumn;
    @FXML private Label resultSummaryLabel;
    @FXML private Label librarySummaryLabel;
    @FXML private ProgressIndicator progressIndicator;

    @FXML
    private void initialize() {
        fileColumn.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().fileName()));
        pageColumn.setCellValueFactory(data ->
                new SimpleStringProperty(String.valueOf(data.getValue().pageNumber())));
        snippetColumn.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().snippet()));

        resultsTable.setItems(results);
        resultsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        resultsTable.setPlaceholder(new Label("Sin resultados todavía."));
        progressIndicator.setVisible(false);
        refreshLibrarySummary();
    }

    void setStatusListener(Consumer<String> statusListener) {
        this.statusListener = statusListener == null ? message -> {
        } : statusListener;
    }

    void refreshLibrarySummary() {
        int count = library.documentCount();
        librarySummaryLabel.setText(
                count + (count == 1 ? " documento indexado" : " documentos indexados")
        );
    }

    @FXML
    private void onSearch() {
        String query = queryField.getText() == null ? "" : queryField.getText().trim();
        if (query.isBlank()) {
            results.clear();
            resultSummaryLabel.setText("Escribe una palabra o frase para buscar.");
            statusListener.accept("Consulta vacía");
            return;
        }

        if (library.documentCount() == 0) {
            results.clear();
            resultSummaryLabel.setText("No hay documentos indexados. Ve a Importar y sube PDFs.");
            statusListener.accept("Sin documentos para buscar");
            return;
        }

        progressIndicator.setVisible(true);
        queryField.setDisable(true);
        statusListener.accept("Buscando…");

        Task<List<SearchHit>> task = new Task<>() {
            @Override
            protected List<SearchHit> call() {
                return library.search(query);
            }
        };

        task.setOnSucceeded(e -> {
            List<SearchHit> hits = task.getValue();
            results.setAll(hits);
            resultSummaryLabel.setText(formatSummary(hits.size(), query));
            statusListener.accept(hits.size() + " coincidencia(s)");
            progressIndicator.setVisible(false);
            queryField.setDisable(false);
            refreshLibrarySummary();
        });

        task.setOnFailed(e -> {
            results.clear();
            resultSummaryLabel.setText("No se pudo completar la búsqueda.");
            statusListener.accept("Error en la búsqueda");
            progressIndicator.setVisible(false);
            queryField.setDisable(false);
        });

        Thread worker = new Thread(task, "pdf-search");
        worker.setDaemon(true);
        worker.start();
    }

    private static String formatSummary(int count, String query) {
        if (count == 0) {
            return "Sin coincidencias para \"" + query + "\"";
        }
        return String.format(
                Locale.ROOT,
                "%d coincidencia%s para \"%s\"",
                count,
                count == 1 ? "" : "s",
                query
        );
    }
}
