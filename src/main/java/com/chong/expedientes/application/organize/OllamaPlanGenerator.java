package com.chong.expedientes.application.organize;

import com.chong.expedientes.domain.model.IndexedDocument;
import com.chong.expedientes.domain.model.OrganizationPlan;
import com.chong.expedientes.domain.model.PageFacts;
import com.chong.expedientes.infrastructure.ai.OllamaClient;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Pide a Ollama un plan JSON. No ejecuta nada; solo propone.
 */
public class OllamaPlanGenerator {

    private static final String SYSTEM = """
            Eres un planificador de organización de PDFs. NO eres un chatbot.
            Responde SOLO JSON válido con esta forma exacta:
            {
              "summary": "texto corto",
              "operations": [
                {
                  "outputFileName": "nombre.pdf",
                  "reason": "por qué",
                  "pages": [
                    {"documentId":"D0","pageNumber":1}
                  ]
                }
              ]
            }
            Reglas estrictas:
            - Usa SOLO documentId del catálogo (D0, D1, D2...). NUNCA inventes UUIDs.
            - pageNumber debe existir en el catálogo para ese documentId.
            - No inventes páginas ni documentos.
            - Si no especifican nombre, inventa uno descriptivo con folio/tipo.
            - Ordena páginas según la instrucción.
            - Puedes crear uno o varios PDFs.
            """;

    private final OllamaClient client;
    private final PageInventoryBuilder inventoryBuilder;
    private final PlanJsonParser parser;
    private final PlanSanitizer sanitizer;

    public OllamaPlanGenerator(
            OllamaClient client,
            PageInventoryBuilder inventoryBuilder,
            PlanJsonParser parser
    ) {
        this(client, inventoryBuilder, parser, new PlanSanitizer());
    }

    public OllamaPlanGenerator(
            OllamaClient client,
            PageInventoryBuilder inventoryBuilder,
            PlanJsonParser parser,
            PlanSanitizer sanitizer
    ) {
        this.client = client;
        this.inventoryBuilder = inventoryBuilder;
        this.parser = parser;
        this.sanitizer = sanitizer;
    }

    public boolean isAvailable() {
        return client.isAvailable();
    }

    public Optional<OrganizationPlan> generate(String instruction, List<PageFacts> pages) {
        return generate(instruction, pages, List.of());
    }

    public Optional<OrganizationPlan> generate(
            String instruction,
            List<PageFacts> pages,
            List<IndexedDocument> documents
    ) {
        if (!client.isAvailable() || pages.isEmpty()) {
            return Optional.empty();
        }

        List<IndexedDocument> docs = documents == null || documents.isEmpty()
                ? distinctDocuments(pages)
                : documents;

        Map<String, String> aliasToId = sanitizer.buildAliases(docs);
        Map<String, String> idToAlias = new HashMap<>();
        aliasToId.forEach((alias, id) -> idToAlias.put(id, alias));

        String catalog = inventoryBuilder.toCompactCatalog(pages, 250, idToAlias);
        String allowedIds = String.join(", ", aliasToId.keySet());
        String user = """
                Instrucción del usuario:
                %s
                
                documentId permitidos: %s
                
                Catálogo de páginas (documentId|archivo|página|campos|snippet):
                %s
                
                Genera el plan JSON usando SOLO esos documentId.
                """.formatted(instruction, allowedIds, catalog);

        return client.chatJson(SYSTEM, user)
                .flatMap(json -> parser.parse(instruction, json, "ollama:" + client.model()))
                .map(plan -> sanitizer.remapAliases(plan, aliasToId));
    }

    private List<IndexedDocument> distinctDocuments(List<PageFacts> pages) {
        return pages.stream()
                .collect(Collectors.toMap(
                        PageFacts::documentId,
                        page -> new IndexedDocument(
                                page.documentId(),
                                page.path(),
                                page.fileName(),
                                0,
                                page.pageNumber(),
                                page.documentId(),
                                List.of(),
                                IndexedDocument.IndexStatus.INDEXED
                        ),
                        (a, b) -> a,
                        java.util.LinkedHashMap::new
                ))
                .values()
                .stream()
                .toList();
    }
}
