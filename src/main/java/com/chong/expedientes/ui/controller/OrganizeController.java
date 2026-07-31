package com.chong.expedientes.ui.controller;

import com.chong.expedientes.application.DocumentLibrary;
import com.chong.expedientes.application.organize.OrganizationService;
import com.chong.expedientes.domain.model.CreatePdfOperation;
import com.chong.expedientes.domain.model.IndexedDocument;
import com.chong.expedientes.domain.model.OrganizationPlan;
import com.chong.expedientes.domain.model.OrganizationResult;
import com.chong.expedientes.ui.Dialogs;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.stage.DirectoryChooser;
import javafx.stage.Window;

import java.awt.Desktop;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

public class OrganizeController {

    private final OrganizationService organizationService =
            new OrganizationService(DocumentLibrary.getInstance());

    private final ObservableList<SelectableDocument> documents = FXCollections.observableArrayList();
    private final ObservableList<PreviewRow> previewRows = FXCollections.observableArrayList();

    private OrganizationPlan currentPlan;
    private Path previewDirectory;
    private Path outputDirectory;
    private final Map<String, Path> previewPathsByName = new HashMap<>();

    private Consumer<String> statusListener = message -> {
    };

    @FXML private ListView<SelectableDocument> documentList;
    @FXML private TextArea instructionArea;
    @FXML private Label plannerStatusLabel;
    @FXML private Label planSummaryLabel;
    @FXML private Label inventoryLabel;
    @FXML private Label selectionLabel;
    @FXML private Label statusLabel;
    @FXML private ProgressIndicator progressIndicator;
    @FXML private Button organizeButton;
    @FXML private Button openPreviewButton;
    @FXML private Button exportButton;
    @FXML private TextField outputDirField;
    @FXML private TableView<PreviewRow> previewTable;
    @FXML private TableColumn<PreviewRow, Boolean> exportColumn;
    @FXML private TableColumn<PreviewRow, String> outputColumn;
    @FXML private TableColumn<PreviewRow, String> pagesColumn;
    @FXML private TableColumn<PreviewRow, String> reasonColumn;

    @FXML
    private void initialize() {
        documentList.setItems(documents);
        documentList.setCellFactory(list -> new DocumentCheckCell());

        exportColumn.setCellValueFactory(data -> data.getValue().exportProperty());
        exportColumn.setCellFactory(column -> new TableCell<>() {
            private final CheckBox checkBox = new CheckBox();

            {
                setAlignment(Pos.CENTER);
                checkBox.getStyleClass().add("app-check");
            }

            @Override
            protected void updateItem(Boolean item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || getTableRow() == null || getTableRow().getItem() == null) {
                    setGraphic(null);
                    return;
                }
                PreviewRow row = getTableRow().getItem();
                checkBox.setOnAction(null);
                checkBox.setSelected(row.isExport());
                checkBox.setOnAction(event -> row.exportProperty().set(checkBox.isSelected()));
                setGraphic(checkBox);
            }
        });
        exportColumn.setEditable(false);
        exportColumn.setStyle("-fx-alignment: CENTER;");

        outputColumn.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().outputName()));
        pagesColumn.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().pagesLabel()));
        reasonColumn.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().reason()));

        previewTable.setItems(previewRows);
        previewTable.setEditable(false);
        previewTable.getSelectionModel().setSelectionMode(javafx.scene.control.SelectionMode.SINGLE);
        previewTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        previewTable.setPlaceholder(new Label("Aquí verás los PDFs propuestos para revisarlos."));
        previewTable.getSelectionModel().selectedItemProperty().addListener((obs, old, selected) ->
                openPreviewButton.setDisable(selected == null || selected.previewPath() == null));

        progressIndicator.setVisible(false);
        openPreviewButton.setDisable(true);
        exportButton.setDisable(true);

        Path defaultOut = Path.of(System.getProperty("user.home"), "Oliv.ia", "salida");
        outputDirectory = defaultOut;
        outputDirField.setText(defaultOut.toString());

        refreshStatus();
    }

    @FXML
    private void onMarkAllExport() {
        previewRows.forEach(row -> row.exportProperty().set(true));
        previewTable.refresh();
        setStatus("Todos marcados para exportar");
    }

    @FXML
    private void onUnmarkAllExport() {
        previewRows.forEach(row -> row.exportProperty().set(false));
        previewTable.refresh();
        setStatus("Ninguno marcado para exportar");
    }

    void setStatusListener(Consumer<String> statusListener) {
        this.statusListener = statusListener == null ? message -> {
        } : statusListener;
    }

    void refreshStatus() {
        plannerStatusLabel.setText(organizationService.plannerStatus());
        reloadDocuments();
        updateSelectionLabel();
        updateInventoryLabel();
    }

    @FXML
    private void onSelectAllDocs() {
        for (SelectableDocument doc : documents) {
            doc.selectedProperty().set(true);
        }
        documentList.refresh();
        updateSelectionLabel();
        updateInventoryLabel();
    }

    @FXML
    private void onSelectNoneDocs() {
        for (SelectableDocument doc : documents) {
            doc.selectedProperty().set(false);
        }
        documentList.refresh();
        updateSelectionLabel();
        updateInventoryLabel();
    }

    @FXML
    private void onOrganize() {
        List<IndexedDocument> selected = selectedDocuments();
        if (selected.isEmpty()) {
            showError("Sin PDFs", "Selecciona al menos un PDF de la lista izquierda.");
            return;
        }

        String instruction = instructionArea.getText() == null ? "" : instructionArea.getText().trim();
        if (instruction.isBlank()) {
            showError("Instrucción vacía", "Escribe qué quieres hacer con esos PDFs.");
            return;
        }

        setBusy(true);
        setStatus("Organizando con la instrucción actual…");
        planSummaryLabel.setText("Procesando instrucción nueva…");
        clearReview();

        Task<OrganizePreview> task = new Task<>() {
            @Override
            protected OrganizePreview call() throws Exception {
                OrganizationPlan plan = organizationService.createPlan(instruction, selected);
                Path previewDir = Files.createTempDirectory("expedientes-preview-");
                OrganizationResult result = organizationService.execute(plan, previewDir, selected);
                return new OrganizePreview(plan, result, selected, previewDir);
            }
        };

        task.setOnSucceeded(e -> {
            OrganizePreview preview = task.getValue();
            currentPlan = preview.plan();
            previewDirectory = preview.previewDirectory();
            previewPathsByName.clear();

            List<Path> files = preview.result().generatedFiles();
            List<CreatePdfOperation> operations = preview.plan().operations();
            List<PreviewRow> rows = new ArrayList<>();
            for (int i = 0; i < operations.size(); i++) {
                CreatePdfOperation op = operations.get(i);
                Path path = i < files.size() ? files.get(i) : null;
                if (path != null) {
                    previewPathsByName.put(op.outputFileName(), path);
                }
                PreviewRow row = new PreviewRow(op.outputFileName(), op.pages().size(), op.reason(), path);
                rows.add(row);
            }
            previewRows.setAll(rows);
            planSummaryLabel.setText(
                    preview.plan().summary()
                            + " · Revisa y marca qué exportar. Nada se guarda en tu carpeta aún."
            );
            exportButton.setDisable(false);
            openPreviewButton.setDisable(previewRows.isEmpty());
            if (!previewRows.isEmpty()) {
                previewTable.getSelectionModel().selectFirst();
            }
            setBusy(false);
            setStatus("Revisión lista · " + previewRows.size() + " PDF(s) propuestos");
        });

        task.setOnFailed(e -> {
            clearReview();
            setBusy(false);
            String message = String.valueOf(task.getException().getMessage());
            planSummaryLabel.setText("No se pudo organizar");
            setStatus(message);
            showError("No se pudo organizar", message);
        });

        Thread worker = new Thread(task, "organize-preview");
        worker.setDaemon(true);
        worker.start();
    }

    @FXML
    private void onOpenPreview() {
        PreviewRow selected = previewTable.getSelectionModel().getSelectedItem();
        if (selected == null || selected.previewPath() == null) {
            setStatus("Selecciona un PDF propuesto para abrirlo.");
            return;
        }
        openFile(selected.previewPath());
    }

    @FXML
    private void onChooseOutputDir() {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("Carpeta de exportación");
        Window window = instructionArea.getScene().getWindow();
        File folder = chooser.showDialog(window);
        if (folder == null) {
            return;
        }
        outputDirectory = folder.toPath();
        outputDirField.setText(outputDirectory.toString());
        setStatus("Exportación: " + outputDirectory);
    }

    @FXML
    private void onExport() {
        if (currentPlan == null || previewRows.isEmpty()) {
            showError("Sin revisión", "Primero organiza y revisa los PDFs propuestos.");
            return;
        }

        List<PreviewRow> approved = previewRows.stream()
                .filter(PreviewRow::isExport)
                .toList();
        if (approved.isEmpty()) {
            showError("Nada marcado", "Marca al menos un PDF en la columna Exportar.");
            return;
        }

        Path out = resolveOutputDirectory();
        if (out == null) {
            return;
        }

        setBusy(true);
        setStatus("Exportando…");

        Task<List<Path>> task = new Task<>() {
            @Override
            protected List<Path> call() throws Exception {
                Files.createDirectories(out);
                List<Path> exported = new ArrayList<>();
                for (PreviewRow row : approved) {
                    Path preview = previewPathsByName.get(row.outputName());
                    if (preview == null || !Files.exists(preview)) {
                        throw new IOException("Vista previa no encontrada: " + row.outputName());
                    }
                    Path target = uniquePath(out.resolve(row.outputName()));
                    Files.copy(preview, target, StandardCopyOption.REPLACE_EXISTING);
                    exported.add(target);
                }
                return exported;
            }
        };

        task.setOnSucceeded(e -> {
            List<Path> exported = task.getValue();
            setBusy(false);
            setStatus("Exportados " + exported.size() + " PDF(s)");
            Dialogs.info(
                    instructionArea,
                    "Exportación lista",
                    exported.size() + " archivo(s) guardados en:\n" + out
                            + "\n\nLos originales no fueron modificados."
            );
            try {
                if (Desktop.isDesktopSupported()) {
                    Desktop.getDesktop().open(out.toFile());
                }
            } catch (Exception ignored) {
                // optional
            }
        });

        task.setOnFailed(e -> {
            setBusy(false);
            String message = String.valueOf(task.getException().getMessage());
            setStatus("Error al exportar");
            showError("No se pudo exportar", message);
        });

        Thread worker = new Thread(task, "organize-export");
        worker.setDaemon(true);
        worker.start();
    }

    private void reloadDocuments() {
        Set<String> previouslySelected = documents.stream()
                .filter(SelectableDocument::isSelected)
                .map(doc -> doc.document().documentId())
                .collect(Collectors.toSet());
        boolean firstLoad = documents.isEmpty();

        List<SelectableDocument> next = new ArrayList<>();
        for (IndexedDocument document : organizationService.documents()) {
            boolean selected = firstLoad || previouslySelected.contains(document.documentId());
            // Si es la primera carga, seleccionar todos por defecto.
            if (firstLoad) {
                selected = true;
            }
            SelectableDocument item = new SelectableDocument(document, selected);
            item.selectedProperty().addListener((obs, old, value) -> {
                updateSelectionLabel();
                updateInventoryLabel();
            });
            next.add(item);
        }
        documents.setAll(next);
    }

    private List<IndexedDocument> selectedDocuments() {
        return documents.stream()
                .filter(SelectableDocument::isSelected)
                .map(SelectableDocument::document)
                .toList();
    }

    private void updateSelectionLabel() {
        long count = documents.stream().filter(SelectableDocument::isSelected).count();
        selectionLabel.setText(count + (count == 1 ? " seleccionado" : " seleccionados")
                + " de " + documents.size());
    }

    private void updateInventoryLabel() {
        List<IndexedDocument> selected = selectedDocuments();
        int pages = selected.stream().mapToInt(IndexedDocument::pageCount).sum();
        inventoryLabel.setText(
                selected.size() + (selected.size() == 1 ? " PDF" : " PDFs")
                        + " · " + pages + " páginas"
        );
    }

    private void clearReview() {
        currentPlan = null;
        previewRows.clear();
        previewPathsByName.clear();
        exportButton.setDisable(true);
        openPreviewButton.setDisable(true);
    }

    private Path resolveOutputDirectory() {
        String typed = outputDirField.getText() == null ? "" : outputDirField.getText().trim();
        if (!typed.isBlank()) {
            outputDirectory = Path.of(typed);
        }
        if (outputDirectory == null) {
            showError("Carpeta de exportación", "Elige dónde guardar los PDFs finales.");
            return null;
        }
        return outputDirectory;
    }

    private static Path uniquePath(Path desired) throws IOException {
        if (!Files.exists(desired)) {
            return desired;
        }
        String fileName = desired.getFileName().toString();
        String base = fileName.endsWith(".pdf") ? fileName.substring(0, fileName.length() - 4) : fileName;
        Path parent = desired.getParent();
        int i = 2;
        while (true) {
            Path candidate = parent.resolve(base + "_" + i + ".pdf");
            if (!Files.exists(candidate)) {
                return candidate;
            }
            i++;
        }
    }

    private void openFile(Path path) {
        try {
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(path.toFile());
            } else {
                setStatus(path.toString());
            }
        } catch (Exception exception) {
            showError("No se pudo abrir", exception.getMessage());
        }
    }

    private void setBusy(boolean busy) {
        progressIndicator.setVisible(busy);
        organizeButton.setDisable(busy);
        instructionArea.setDisable(busy);
        documentList.setDisable(busy);
        exportButton.setDisable(busy || previewRows.isEmpty());
        openPreviewButton.setDisable(busy || previewTable.getSelectionModel().getSelectedItem() == null);
    }

    private void setStatus(String message) {
        statusLabel.setText(message);
        statusListener.accept(message);
    }

    private void showError(String header, String content) {
        Dialogs.error(instructionArea, header, content);
    }

    private record OrganizePreview(
            OrganizationPlan plan,
            OrganizationResult result,
            List<IndexedDocument> selectedDocuments,
            Path previewDirectory
    ) {
    }

    public static final class SelectableDocument {
        private final IndexedDocument document;
        private final BooleanProperty selected;

        SelectableDocument(IndexedDocument document, boolean selected) {
            this.document = document;
            this.selected = new SimpleBooleanProperty(selected);
        }

        IndexedDocument document() {
            return document;
        }

        boolean isSelected() {
            return selected.get();
        }

        BooleanProperty selectedProperty() {
            return selected;
        }

        @Override
        public String toString() {
            return document.fileName() + " (" + document.pageCount() + " pág.)";
        }
    }

    public static final class PreviewRow {
        private final String outputName;
        private final int pageCount;
        private final String reason;
        private final Path previewPath;
        private final BooleanProperty export = new SimpleBooleanProperty(true);

        PreviewRow(String outputName, int pageCount, String reason, Path previewPath) {
            this.outputName = outputName;
            this.pageCount = pageCount;
            this.reason = reason;
            this.previewPath = previewPath;
        }

        String outputName() {
            return outputName;
        }

        String reason() {
            return reason;
        }

        Path previewPath() {
            return previewPath;
        }

        boolean isExport() {
            return export.get();
        }

        BooleanProperty exportProperty() {
            return export;
        }

        String pagesLabel() {
            return String.valueOf(pageCount);
        }
    }

    private static final class DocumentCheckCell extends ListCell<SelectableDocument> {
        private final CheckBox checkBox = new CheckBox();
        private final Label nameLabel = new Label();
        private final HBox root = new HBox(10, checkBox, nameLabel);
        private BooleanProperty boundProperty;

        private DocumentCheckCell() {
            checkBox.setAllowIndeterminate(false);
            checkBox.getStyleClass().add("app-check");
            nameLabel.setTextOverrun(OverrunStyle.ELLIPSIS);
            nameLabel.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(nameLabel, Priority.ALWAYS);
            root.setAlignment(Pos.CENTER_LEFT);
            root.setMaxWidth(Double.MAX_VALUE);
            setAlignment(Pos.CENTER_LEFT);
        }

        @Override
        protected void updateItem(SelectableDocument item, boolean empty) {
            super.updateItem(item, empty);
            if (boundProperty != null) {
                checkBox.selectedProperty().unbindBidirectional(boundProperty);
                boundProperty = null;
            }
            if (empty || item == null) {
                setGraphic(null);
                setText(null);
                return;
            }
            boundProperty = item.selectedProperty();
            checkBox.selectedProperty().bindBidirectional(boundProperty);
            nameLabel.setText(item.toString());
            setGraphic(root);
            setText(null);
        }
    }
}
