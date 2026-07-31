package com.chong.expedientes.application.organize;

import com.chong.expedientes.application.DocumentLibrary;
import com.chong.expedientes.application.detection.EntityDetector;
import com.chong.expedientes.domain.model.CreatePdfOperation;
import com.chong.expedientes.domain.model.IndexedDocument;
import com.chong.expedientes.domain.model.OrganizationPlan;
import com.chong.expedientes.domain.model.OrganizationResult;
import com.chong.expedientes.domain.model.PageFacts;
import com.chong.expedientes.domain.model.SourcePageRef;
import com.chong.expedientes.infrastructure.ai.OllamaClient;
import com.chong.expedientes.infrastructure.pdf.PdfAssemblyService;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Orquesta: inventario → plan (IA o heurística) → validación Java → PDFs nuevos.
 */
public class OrganizationService {

    private final DocumentLibrary library;
    private final PageInventoryBuilder inventoryBuilder;
    private final HeuristicPlanGenerator heuristicPlanGenerator;
    private final OllamaPlanGenerator ollamaPlanGenerator;
    private final PlanValidator planValidator;
    private final PlanSanitizer planSanitizer;
    private final PdfAssemblyService assemblyService;

    public OrganizationService(DocumentLibrary library) {
        this(
                library,
                new PageInventoryBuilder(new EntityDetector()),
                new HeuristicPlanGenerator(),
                new OllamaPlanGenerator(new OllamaClient(), new PageInventoryBuilder(new EntityDetector()), new PlanJsonParser()),
                new PlanValidator(),
                new PlanSanitizer(),
                new PdfAssemblyService()
        );
    }

    OrganizationService(
            DocumentLibrary library,
            PageInventoryBuilder inventoryBuilder,
            HeuristicPlanGenerator heuristicPlanGenerator,
            OllamaPlanGenerator ollamaPlanGenerator,
            PlanValidator planValidator,
            PlanSanitizer planSanitizer,
            PdfAssemblyService assemblyService
    ) {
        this.library = library;
        this.inventoryBuilder = inventoryBuilder;
        this.heuristicPlanGenerator = heuristicPlanGenerator;
        this.ollamaPlanGenerator = ollamaPlanGenerator;
        this.planValidator = planValidator;
        this.planSanitizer = planSanitizer;
        this.assemblyService = assemblyService;
    }

    public String plannerStatus() {
        return "Heurística rápida · IA solo en instrucciones abiertas";
    }

    public List<IndexedDocument> documents() {
        return library.documents();
    }

    public List<PageFacts> inventory() {
        return inventoryBuilder.build(library.documents());
    }

    public List<PageFacts> inventory(List<IndexedDocument> selected) {
        return inventoryBuilder.build(selected);
    }

    public OrganizationPlan createPlan(String instruction, List<IndexedDocument> selectedDocuments) {
        List<IndexedDocument> documents = requireSelected(selectedDocuments);
        if (instruction == null || instruction.isBlank()) {
            throw new IllegalArgumentException("Escribe una instrucción de organización.");
        }

        List<PageFacts> pages = inventoryBuilder.build(documents);

        // Instrucciones claras (ordenar/acomodar por folio, un solo PDF, etc.):
        // NO llamar a Ollama — es lento y suele inventar subconjuntos incorrectos.
        if (heuristicPlanGenerator.isDeterministic(instruction)) {
            OrganizationPlan heuristic = heuristicPlanGenerator.generate(instruction, pages);
            OrganizationPlan sanitized = planSanitizer.sanitize(heuristic, documents)
                    .orElse(heuristic);
            if (sanitized.isEmpty()) {
                throw new IllegalStateException(
                        "No se pudo organizar. Revisa la instrucción o el texto indexado."
                );
            }
            return planValidator.validate(sanitized, documents);
        }

        OrganizationPlan fromAi = ollamaPlanGenerator.generate(instruction, pages, documents)
                .flatMap(plan -> planSanitizer.sanitize(plan, documents))
                .map(plan -> tryValidate(plan, documents))
                .orElse(null);

        if (fromAi != null) {
            return fromAi;
        }

        OrganizationPlan heuristic = heuristicPlanGenerator.generate(instruction, pages);
        OrganizationPlan sanitizedHeuristic = planSanitizer.sanitize(heuristic, documents)
                .orElse(heuristic);

        if (sanitizedHeuristic.isEmpty()) {
            throw new IllegalStateException(
                    "No se pudo organizar con páginas. Revisa la instrucción o el texto/OCR indexado."
            );
        }

        return planValidator.validate(sanitizedHeuristic, documents);
    }

    private OrganizationPlan tryValidate(OrganizationPlan plan, List<IndexedDocument> documents) {
        try {
            return planValidator.validate(plan, documents);
        } catch (RuntimeException exception) {
            return null;
        }
    }

    /**
     * @deprecated usar {@link #createPlan(String, List)}
     */
    public OrganizationPlan createPlan(String instruction) {
        return createPlan(instruction, library.documents());
    }

    public OrganizationResult execute(
            OrganizationPlan plan,
            Path outputDirectory,
            List<IndexedDocument> selectedDocuments
    ) {
        List<IndexedDocument> documents = requireSelected(selectedDocuments);
        OrganizationPlan validated = planValidator.validate(plan, documents);

        Map<String, IndexedDocument> byId = documents.stream()
                .collect(Collectors.toMap(IndexedDocument::documentId, Function.identity(), (a, b) -> a));

        List<Path> generated = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        for (CreatePdfOperation operation : validated.operations()) {
            Path file = assemblyService.createPdf(operation, byId, outputDirectory);
            generated.add(file);
            warnings.add(operation.outputFileName() + ": " + operation.pages().size()
                    + " páginas · " + operation.reason());
        }

        return new OrganizationResult(validated, generated, warnings);
    }

    public OrganizationResult execute(OrganizationPlan plan, Path outputDirectory) {
        return execute(plan, outputDirectory, library.documents());
    }

    public List<String> describeSources(
            CreatePdfOperation operation,
            List<IndexedDocument> selectedDocuments
    ) {
        Map<String, IndexedDocument> byId = selectedDocuments.stream()
                .collect(Collectors.toMap(IndexedDocument::documentId, Function.identity(), (a, b) -> a));

        List<String> lines = new ArrayList<>();
        for (SourcePageRef ref : operation.pages()) {
            IndexedDocument doc = byId.get(ref.documentId());
            String name = doc == null ? ref.documentId() : doc.fileName();
            lines.add(name + " · página " + ref.pageNumber());
        }
        return List.copyOf(lines);
    }

    public OrganizationPlan keepOnly(
            OrganizationPlan plan,
            Set<String> outputFileNames
    ) {
        Objects.requireNonNull(plan, "plan");
        List<CreatePdfOperation> kept = plan.operations().stream()
                .filter(op -> outputFileNames.contains(op.outputFileName()))
                .toList();
        return new OrganizationPlan(
                plan.instruction(),
                plan.summary(),
                plan.generatedBy(),
                kept
        );
    }

    private static List<IndexedDocument> requireSelected(List<IndexedDocument> selectedDocuments) {
        if (selectedDocuments == null || selectedDocuments.isEmpty()) {
            throw new IllegalStateException("Selecciona al menos un PDF para organizar.");
        }
        return List.copyOf(selectedDocuments);
    }
}
