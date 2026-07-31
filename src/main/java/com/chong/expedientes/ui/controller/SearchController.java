package com.chong.expedientes.ui.controller;

import com.chong.expedientes.application.DocumentLibrary;
import com.chong.expedientes.application.search.ContextualSearchService;
import com.chong.expedientes.domain.model.SearchHit;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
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
    @FXML private TextArea contextArea;
    @FXML private Button aiSearchButton;
    @FXML private TableView<SearchHit> resultsTable;
    @FXML private TableColumn<SearchHit, String> fileColumn;
    @FXML private TableColumn<SearchHit, String> pageColumn;
    @FXML private TableColumn<SearchHit, String> snippetColumn;
    @FXML private Label resultSummaryLabel;
    @FXML private Label librarySummaryLabel;
    @FXML private Label aiStatusLabel;
    @FXML private ProgressIndicator progressIndicator;

    @FXML
    private void initialize() {
        fileColumn.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().fileName()));
        pageColumn.setCellValueFactory(data ->
                new SimpleStringProperty(String.valueOf(data.getValue().pageNumber())));
        snippetColumn.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().snippet()));

        resultsTable.setItems(results);
        resultsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        resultsTable.setPlaceholder(new Label("No results yet."));
        progressIndicator.setVisible(false);
        refreshLibrarySummary();
        refreshAiStatus();
    }

    void setStatusListener(Consumer<String> statusListener) {
        this.statusListener = statusListener == null ? message -> {
        } : statusListener;
    }

    void refreshLibrarySummary() {
        int count = library.documentCount();
        librarySummaryLabel.setText(
                count + (count == 1 ? " indexed document" : " indexed documents")
        );
        refreshAiStatus();
    }

    private void refreshAiStatus() {
        if (aiStatusLabel == null) {
            return;
        }
        if (library.isAiSearchAvailable()) {
            aiStatusLabel.setText("AI available (Ollama)");
        } else {
            aiStatusLabel.setText("AI unavailable · broad local search");
        }
    }

    @FXML
    private void onSearch() {
        String query = queryField.getText() == null ? "" : queryField.getText().trim();
        if (query.isBlank()) {
            results.clear();
            resultSummaryLabel.setText("Enter a word or phrase to search.");
            statusListener.accept("Empty query");
            return;
        }

        if (library.documentCount() == 0) {
            results.clear();
            resultSummaryLabel.setText("No indexed documents. Go to Import and upload PDFs.");
            statusListener.accept("No documents to search");
            return;
        }

        setBusy(true);
        statusListener.accept("Searching…");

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
            statusListener.accept(hits.size() + " match(es)");
            setBusy(false);
            refreshLibrarySummary();
        });

        task.setOnFailed(e -> {
            results.clear();
            resultSummaryLabel.setText("Search could not be completed.");
            statusListener.accept("Search error");
            setBusy(false);
        });

        Thread worker = new Thread(task, "pdf-search");
        worker.setDaemon(true);
        worker.start();
    }

    @FXML
    private void onContextualSearch() {
        String context = contextArea.getText() == null ? "" : contextArea.getText().trim();
        if (context.isBlank()) {
            results.clear();
            resultSummaryLabel.setText("Describe a context so AI can help you search.");
            statusListener.accept("Empty context");
            return;
        }

        if (library.documentCount() == 0) {
            results.clear();
            resultSummaryLabel.setText("No indexed documents. Go to Import and upload PDFs.");
            statusListener.accept("No documents to search");
            return;
        }

        setBusy(true);
        statusListener.accept(library.isAiSearchAvailable()
                ? "Searching with AI…"
                : "AI unavailable · broad search…");

        Task<ContextualSearchService.ContextualSearchResult> task = new Task<>() {
            @Override
            protected ContextualSearchService.ContextualSearchResult call() {
                return library.searchWithContext(context);
            }
        };

        task.setOnSucceeded(e -> {
            ContextualSearchService.ContextualSearchResult result = task.getValue();
            results.setAll(result.hits());
            resultSummaryLabel.setText(formatContextualSummary(result));
            statusListener.accept(result.hits().size() + " suggestion(s) · " + result.engine());
            setBusy(false);
            refreshLibrarySummary();
        });

        task.setOnFailed(e -> {
            results.clear();
            resultSummaryLabel.setText("Contextual search could not be completed.");
            statusListener.accept("AI search error");
            setBusy(false);
        });

        Thread worker = new Thread(task, "pdf-contextual-search");
        worker.setDaemon(true);
        worker.start();
    }

    private void setBusy(boolean busy) {
        progressIndicator.setVisible(busy);
        queryField.setDisable(busy);
        if (contextArea != null) {
            contextArea.setDisable(busy);
        }
        if (aiSearchButton != null) {
            aiSearchButton.setDisable(busy);
        }
    }

    private static String formatSummary(int count, String query) {
        if (count == 0) {
            return "No matches for \"" + query + "\"";
        }
        return String.format(
                Locale.ROOT,
                "%d match%s for \"%s\"",
                count,
                count == 1 ? "" : "es",
                query
        );
    }

    private static String formatContextualSummary(ContextualSearchService.ContextualSearchResult result) {
        int count = result.hits().size();
        String interpretation = result.interpretation();
        if (count == 0) {
            return interpretation.isBlank()
                    ? "No suggestions for that context"
                    : interpretation + " · no matches";
        }
        return String.format(
                Locale.ROOT,
                "%s · %d suggestion%s",
                interpretation,
                count,
                count == 1 ? "" : "s"
        );
    }
}
