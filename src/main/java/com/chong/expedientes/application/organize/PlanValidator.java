package com.chong.expedientes.application.organize;

import com.chong.expedientes.domain.model.CreatePdfOperation;
import com.chong.expedientes.domain.model.IndexedDocument;
import com.chong.expedientes.domain.model.OrganizationPlan;
import com.chong.expedientes.domain.model.SourcePageRef;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Valida que el plan solo use operaciones permitidas y páginas existentes.
 */
public class PlanValidator {

    private static final Pattern SAFE_NAME = Pattern.compile("^[\\w.\\- ()áéíóúÁÉÍÓÚñÑ]+\\.pdf$", Pattern.CASE_INSENSITIVE);

    public OrganizationPlan validate(OrganizationPlan plan, List<IndexedDocument> documents) {
        if (plan == null) {
            throw new IllegalArgumentException("El plan es nulo");
        }
        if (plan.operations().isEmpty()) {
            throw new IllegalArgumentException("El plan no tiene operaciones");
        }

        Map<String, IndexedDocument> byId = documents.stream()
                .collect(Collectors.toMap(IndexedDocument::documentId, Function.identity(), (a, b) -> a));

        Set<String> usedNames = new HashSet<>();
        for (CreatePdfOperation operation : plan.operations()) {
            String name = sanitizeFileName(operation.outputFileName());
            if (!SAFE_NAME.matcher(name).matches()) {
                throw new IllegalArgumentException("Nombre de archivo no permitido: " + name);
            }
            if (!usedNames.add(name.toLowerCase(Locale.ROOT))) {
                throw new IllegalArgumentException("Nombre duplicado en el plan: " + name);
            }
            if (operation.pages().isEmpty()) {
                throw new IllegalArgumentException("Operación sin páginas: " + name);
            }
            for (SourcePageRef ref : operation.pages()) {
                IndexedDocument doc = byId.get(ref.documentId());
                if (doc == null) {
                    throw new IllegalArgumentException(
                            "Documento desconocido en plan: " + ref.documentId()
                    );
                }
                if (ref.pageNumber() > doc.pageCount()) {
                    throw new IllegalArgumentException(
                            "Página fuera de rango: " + doc.fileName() + " p" + ref.pageNumber()
                    );
                }
            }
        }

        List<CreatePdfOperation> normalized = plan.operations().stream()
                .map(op -> new CreatePdfOperation(
                        sanitizeFileName(op.outputFileName()),
                        op.pages(),
                        op.reason()
                ))
                .toList();

        return new OrganizationPlan(
                plan.instruction(),
                plan.summary(),
                plan.generatedBy(),
                normalized
        );
    }

    static String sanitizeFileName(String raw) {
        String name = raw == null ? "salida.pdf" : raw.trim();
        name = name.replaceAll("[\\\\/:*?\"<>|]", "_");
        if (!name.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
            name = name + ".pdf";
        }
        if (name.length() > 120) {
            name = name.substring(0, 116) + ".pdf";
        }
        return name;
    }
}
