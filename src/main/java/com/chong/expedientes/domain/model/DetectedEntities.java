package com.chong.expedientes.domain.model;

import java.util.List;
import java.util.Optional;

/**
 * Campos importantes detectados en una página.
 */
public record DetectedEntities(
        List<String> folios,
        List<String> rfcs,
        List<String> dates,
        List<String> expedienteNumbers,
        List<String> names,
        List<String> documentTypes,
        List<String> keywords,
        Optional<Integer> internalOrder
) {
    public DetectedEntities {
        folios = folios == null ? List.of() : List.copyOf(folios);
        rfcs = rfcs == null ? List.of() : List.copyOf(rfcs);
        dates = dates == null ? List.of() : List.copyOf(dates);
        expedienteNumbers = expedienteNumbers == null ? List.of() : List.copyOf(expedienteNumbers);
        names = names == null ? List.of() : List.copyOf(names);
        documentTypes = documentTypes == null ? List.of() : List.copyOf(documentTypes);
        keywords = keywords == null ? List.of() : List.copyOf(keywords);
        internalOrder = internalOrder == null ? Optional.empty() : internalOrder;
    }

    public static DetectedEntities empty() {
        return new DetectedEntities(
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                Optional.empty()
        );
    }

    public Optional<String> primaryFolio() {
        return folios.stream().findFirst();
    }

    public Optional<String> primaryExpediente() {
        return expedienteNumbers.stream().findFirst();
    }

    public boolean isEmpty() {
        return folios.isEmpty()
                && rfcs.isEmpty()
                && dates.isEmpty()
                && expedienteNumbers.isEmpty()
                && names.isEmpty()
                && documentTypes.isEmpty()
                && internalOrder.isEmpty();
    }
}
