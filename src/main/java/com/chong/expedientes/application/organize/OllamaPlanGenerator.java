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
            You are a PDF organization planner. You are NOT a chatbot.
            Reply with valid JSON ONLY in this exact shape:
            {
              "summary": "short text",
              "operations": [
                {
                  "outputFileName": "name.pdf",
                  "reason": "why",
                  "pages": [
                    {"documentId":"D0","pageNumber":1}
                  ]
                }
              ]
            }
            Strict rules:
            - Use ONLY documentId values from the catalog (D0, D1, D2...). NEVER invent UUIDs.
            - pageNumber must exist in the catalog for that documentId.
            - Do not invent pages or documents.
            - If no file name is specified, invent a descriptive one with folio/type.
            - Order pages according to the instruction.
            - You may create one or several PDFs.
            - Write summary and reason in English.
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
                User instruction:
                %s
                
                Allowed documentId values: %s
                
                Page catalog (documentId|file|page|fields|snippet):
                %s
                
                Generate the JSON plan using ONLY those documentId values.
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
