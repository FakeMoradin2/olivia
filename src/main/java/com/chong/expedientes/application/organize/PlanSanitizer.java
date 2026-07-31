package com.chong.expedientes.application.organize;

import com.chong.expedientes.domain.model.CreatePdfOperation;
import com.chong.expedientes.domain.model.IndexedDocument;
import com.chong.expedientes.domain.model.OrganizationPlan;
import com.chong.expedientes.domain.model.SourcePageRef;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Corrige planes de la IA cuando inventa documentIds (p. ej. UUID de ejemplo).
 */
public class PlanSanitizer {

    private static final Pattern ALIAS = Pattern.compile("(?i)^(?:d|doc-?)(\\d+)$");

    /**
     * Reemplaza IDs desconocidos, descarta páginas inválidas y operaciones vacías.
     * Si solo hay un PDF seleccionado, cualquier documentId inventado se mapea a ese PDF.
     */
    public Optional<OrganizationPlan> sanitize(OrganizationPlan plan, List<IndexedDocument> documents) {
        if (plan == null || plan.operations().isEmpty() || documents == null || documents.isEmpty()) {
            return Optional.empty();
        }

        Map<String, IndexedDocument> byId = new HashMap<>();
        Map<String, IndexedDocument> byFileName = new HashMap<>();
        for (IndexedDocument document : documents) {
            byId.put(document.documentId(), document);
            byFileName.put(document.fileName().toLowerCase(Locale.ROOT), document);
        }

        IndexedDocument single = documents.size() == 1 ? documents.get(0) : null;

        List<CreatePdfOperation> cleaned = new ArrayList<>();
        for (CreatePdfOperation operation : plan.operations()) {
            List<SourcePageRef> pages = new ArrayList<>();
            for (SourcePageRef ref : operation.pages()) {
                IndexedDocument resolved = resolveDocument(ref.documentId(), documents, byId, byFileName, single);
                if (resolved == null) {
                    continue;
                }
                int page = ref.pageNumber();
                if (page < 1 || page > resolved.pageCount()) {
                    continue;
                }
                pages.add(new SourcePageRef(resolved.documentId(), page));
            }
            if (pages.isEmpty()) {
                continue;
            }
            cleaned.add(new CreatePdfOperation(
                    PlanValidator.sanitizeFileName(operation.outputFileName()),
                    pages,
                    operation.reason()
            ));
        }

        if (cleaned.isEmpty()) {
            return Optional.empty();
        }

        return Optional.of(new OrganizationPlan(
                plan.instruction(),
                plan.summary(),
                plan.generatedBy(),
                cleaned
        ));
    }

    private IndexedDocument resolveDocument(
            String rawId,
            List<IndexedDocument> documents,
            Map<String, IndexedDocument> byId,
            Map<String, IndexedDocument> byFileName,
            IndexedDocument single
    ) {
        if (rawId == null || rawId.isBlank()) {
            return single;
        }

        IndexedDocument exact = byId.get(rawId);
        if (exact != null) {
            return exact;
        }

        Matcher alias = ALIAS.matcher(rawId.trim());
        if (alias.matches()) {
            int index = Integer.parseInt(alias.group(1));
            if (index >= 0 && index < documents.size()) {
                return documents.get(index);
            }
        }

        IndexedDocument byName = byFileName.get(rawId.trim().toLowerCase(Locale.ROOT));
        if (byName != null) {
            return byName;
        }

        // Un solo PDF seleccionado: la IA suele inventar un UUID de ejemplo.
        return single;
    }

    public OrganizationPlan remapAliases(OrganizationPlan plan, Map<String, String> aliasToDocumentId) {
        if (plan == null || aliasToDocumentId == null || aliasToDocumentId.isEmpty()) {
            return plan;
        }

        List<CreatePdfOperation> remapped = new ArrayList<>();
        for (CreatePdfOperation operation : plan.operations()) {
            List<SourcePageRef> pages = new ArrayList<>();
            for (SourcePageRef ref : operation.pages()) {
                String key = ref.documentId().trim().toUpperCase(Locale.ROOT);
                String mapped = aliasToDocumentId.getOrDefault(key, ref.documentId());
                pages.add(new SourcePageRef(mapped, ref.pageNumber()));
            }
            remapped.add(new CreatePdfOperation(
                    operation.outputFileName(),
                    pages,
                    operation.reason()
            ));
        }
        return new OrganizationPlan(
                plan.instruction(),
                plan.summary(),
                plan.generatedBy(),
                remapped
        );
    }

    public Map<String, String> buildAliases(List<IndexedDocument> documents) {
        Map<String, String> aliases = new LinkedHashMap<>();
        for (int i = 0; i < documents.size(); i++) {
            aliases.put("D" + i, documents.get(i).documentId());
        }
        return aliases;
    }
}
