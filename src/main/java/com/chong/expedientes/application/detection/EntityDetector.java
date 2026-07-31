package com.chong.expedientes.application.detection;

import com.chong.expedientes.domain.model.DetectedEntities;
import com.chong.expedientes.util.TextNormalizer;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Detector heurístico de campos frecuentes en expedientes mexicanos.
 */
public class EntityDetector {

    private static final Pattern FOLIO_NUMERO = Pattern.compile(
            "(?i)\\b(?:n[uú]mero\\s+de\\s+folio|no\\.?\\s*de\\s+folio|folio)\\s*[:#.-]\\s*"
                    + "([A-Z]{2,10}-\\d{2,6}-\\d{1,8}|[A-Z0-9]+(?:[-/][A-Z0-9]+){1,4})\\b"
    );

    private static final Pattern FOLIO_LABEL = Pattern.compile(
            "(?i)\\b(?:folio|fol\\.)\\s*[:#.-]\\s*([A-Z0-9]+(?:[-/][A-Z0-9]+)*)\\b"
    );

    private static final Pattern FOLIO_BARE = Pattern.compile(
            "(?i)\\bF[- ]?(\\d{2,8})\\b"
    );

    /** ORDEN INTERNO: 4 de 5  ó  ORDEN=4 */
    private static final Pattern ORDEN_INTERNO = Pattern.compile(
            "(?i)\\bORDEN\\s+INTERNO\\s*[:#.-]?\\s*(\\d+)\\s*(?:de\\s*\\d+)?"
    );
    private static final Pattern ORDEN_CLAVE = Pattern.compile(
            "(?i)\\bORDEN\\s*=\\s*(\\d+)\\b"
    );

    private static final Pattern RFC = Pattern.compile(
            "\\b([A-ZÑ&]{3,4}\\d{6}[A-Z0-9]{3})\\b"
    );
    private static final Pattern DATE = Pattern.compile(
            "\\b(\\d{1,2}[/-]\\d{1,2}[/-]\\d{2,4}|\\d{4}-\\d{2}-\\d{2})\\b"
    );
    private static final Pattern EXPEDIENTE = Pattern.compile(
            "(?i)\\b(?:expediente|exp\\.?|n[uú]mero\\s+de\\s+expediente)\\s*[:#.-]?\\s*"
                    + "([A-Z]{2,10}-\\d{2,6}-\\d{1,8}|[A-Z0-9][-A-Z0-9/]{2,30})"
    );
    private static final Pattern NAME = Pattern.compile(
            "(?i)\\b(?:nombre|cliente|proveedor|solicitante|titular|"
                    + "responsable(?:\\s+del\\s+expediente)?|"
                    + "contribuyente|demandante|demandado|actor|quejoso)\\s*[:.-]?\\s*"
                    + "([A-ZÁÉÍÓÚÑ][A-ZÁÉÍÓÚÑa-záéíóúñ]+(?:\\s+[A-ZÁÉÍÓÚÑ][A-ZÁÉÍÓÚÑa-záéíóúñ]+){1,5})"
    );

    private static final List<String> DOC_TYPES = List.of(
            "contrato", "acta", "identificacion", "identificación", "ine", "pasaporte",
            "factura", "recibo", "poder", "escritura", "dictamen", "oficio", "solicitud",
            "constancia", "cedula", "cédula", "comprobante", "poliza", "póliza", "portada"
    );

    private static final Set<String> FOLIO_STOPWORDS = Set.of(
            "posicion", "posición", "actual", "pagina", "página", "documento", "prueba",
            "sintetico", "sintético", "validar", "ordenamiento"
    );

    public DetectedEntities detect(String text) {
        if (text == null || text.isBlank()) {
            return DetectedEntities.empty();
        }

        List<String> folios = filterFolios(unique(findAll(FOLIO_NUMERO, text, 1)));
        if (folios.isEmpty()) {
            folios = filterFolios(unique(findAll(FOLIO_LABEL, text, 1)));
        }
        if (folios.isEmpty()) {
            folios = unique(findAll(FOLIO_BARE, text, 1).stream()
                    .map(value -> "F-" + value)
                    .toList());
        }

        Optional<Integer> internalOrder = detectInternalOrder(text);

        List<String> rfcs = unique(findAll(RFC, text.toUpperCase(Locale.ROOT), 1));
        List<String> dates = unique(findAll(DATE, text, 1));
        List<String> expedientes = unique(findAll(EXPEDIENTE, text, 1));
        List<String> names = unique(findAll(NAME, text, 1));
        List<String> types = detectDocumentTypes(text);
        List<String> keywords = detectKeywords(text);

        return new DetectedEntities(
                folios, rfcs, dates, expedientes, names, types, keywords, internalOrder
        );
    }

    private Optional<Integer> detectInternalOrder(String text) {
        Matcher interno = ORDEN_INTERNO.matcher(text);
        if (interno.find()) {
            return Optional.of(Integer.parseInt(interno.group(1)));
        }
        Matcher clave = ORDEN_CLAVE.matcher(text);
        if (clave.find()) {
            return Optional.of(Integer.parseInt(clave.group(1)));
        }
        return Optional.empty();
    }

    private List<String> filterFolios(List<String> values) {
        List<String> cleaned = new ArrayList<>();
        for (String value : values) {
            if (value == null || value.isBlank()) {
                continue;
            }
            String normalized = TextNormalizer.normalize(value);
            if (FOLIO_STOPWORDS.contains(normalized)) {
                continue;
            }
            if (normalized.matches("\\d{1,3}") && Integer.parseInt(normalized) <= 100) {
                continue;
            }
            cleaned.add(value.trim());
        }
        return List.copyOf(cleaned);
    }

    private List<String> detectDocumentTypes(String text) {
        String normalized = TextNormalizer.normalize(text);
        List<String> found = new ArrayList<>();
        for (String type : DOC_TYPES) {
            if (normalized.contains(TextNormalizer.normalize(type))) {
                found.add(type);
            }
        }
        return List.copyOf(found);
    }

    private List<String> detectKeywords(String text) {
        String normalized = TextNormalizer.normalize(text);
        List<String> keys = new ArrayList<>();
        if (normalized.contains("portada") || normalized.contains("caratula")) {
            keys.add("portada");
        }
        if (normalized.contains("firma") || normalized.contains("firmado")) {
            keys.add("firma");
        }
        if (normalized.contains("anexo")) {
            keys.add("anexo");
        }
        return List.copyOf(keys);
    }

    private static List<String> findAll(Pattern pattern, String text, int group) {
        List<String> values = new ArrayList<>();
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            values.add(matcher.group(group).trim());
        }
        return values;
    }

    private static List<String> unique(List<String> values) {
        Set<String> set = new LinkedHashSet<>();
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                set.add(value.trim());
            }
        }
        return List.copyOf(set);
    }
}
