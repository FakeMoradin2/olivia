package com.chong.expedientes.application.organize;

import com.chong.expedientes.domain.model.CreatePdfOperation;
import com.chong.expedientes.domain.model.OrganizationPlan;
import com.chong.expedientes.domain.model.PageFacts;
import com.chong.expedientes.domain.model.SourcePageRef;
import com.chong.expedientes.util.TextNormalizer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Generates plans without an LLM for common organization instructions.
 * Cada llamada reinterpreta la instrucción completa (no reutiliza planes previos).
 */
public class HeuristicPlanGenerator {

    private static final Pattern QUOTED = Pattern.compile("[\"“”']([^\"“”']{2,80})[\"“”']");
    private static final Pattern FOLIO_TARGET = Pattern.compile(
            "(?i)\\bfolio\\b\\s*[:#.-]\\s*([A-Z0-9]+(?:[-/][A-Z0-9]+)*)\\b"
    );

    public OrganizationPlan generate(String instruction, List<PageFacts> pages) {
        String normalized = TextNormalizer.normalize(instruction == null ? "" : instruction);
        if (pages.isEmpty()) {
            return new OrganizationPlan(instruction, "No indexed pages", "heuristic", List.of());
        }

        Intent intent = Intent.from(normalized);

        // Separar / un PDF por folio tiene prioridad sobre "un pdf" genérico.
        if (intent.splitByFolio()) {
            return groupByFolio(instruction, pages, intent.nameByPerson());
        }

        if (intent.splitByExpediente()) {
            return groupByExpediente(instruction, pages, intent.nameByPerson());
        }

        if (intent.splitByType()) {
            return groupByDocumentType(instruction, pages);
        }

        if (intent.combineAll() && !intent.folioRelated()) {
            return singlePdf(instruction, pages, "combined_document.pdf",
                    "All pages were merged into a single PDF.");
        }

        // Un solo PDF ordenado por folio (+ orden interno si existe).
        if (intent.singleSortedByFolio()) {
            return sortAllByFolioOnePdf(instruction, pages);
        }

        Optional<String> quoted = extractQuoted(instruction);
        Optional<String> folioTarget = extractFolioTarget(instruction);

        if (folioTarget.isPresent()) {
            String target = folioTarget.get();
            return filterByText(instruction, pages, target, "folio_" + safe(target) + ".pdf",
                    "Pages related to folio " + target);
        }

        boolean asksCustomFileName = extractOutputFileName(instruction).isPresent();
        if (containsAny(normalized, "contrato", "identifica", "corresponde", "relacionad")
                || (quoted.isPresent() && !asksCustomFileName && !intent.nameByPerson())) {
            String topic = quoted.filter(q -> !asksCustomFileName)
                    .orElse(extractTopic(instruction).orElse("contrato"));
            return filterByText(instruction, pages, topic,
                    safe(topic) + ".pdf",
                    "Pages that mention \"" + topic + "\"");
        }

        boolean hasFolios = pages.stream().anyMatch(p -> p.entities().primaryFolio().isPresent());
        if (hasFolios && intent.folioRelated() && intent.wantsSort()) {
            return sortAllByFolioOnePdf(instruction, pages);
        }
        if (hasFolios && intent.folioRelated()) {
            return groupByFolio(instruction, pages, intent.nameByPerson());
        }
        return singlePdf(instruction, pages, "organized.pdf",
                "No clear criterion detected; generated one PDF with all pages.");
    }

    /**
     * True cuando la instrucción es determinista y no conviene llamar a la IA.
     */
    public boolean isDeterministic(String instruction) {
        String normalized = TextNormalizer.normalize(instruction == null ? "" : instruction);
        if (normalized.isBlank()) {
            return false;
        }
        Intent intent = Intent.from(normalized);
        return intent.splitByFolio()
                || intent.splitByExpediente()
                || intent.splitByType()
                || intent.singleSortedByFolio()
                || intent.combineAll()
                || intent.folioRelated()
                || containsAny(normalized, "contrato", "identifica");
    }

    private OrganizationPlan sortAllByFolioOnePdf(String instruction, List<PageFacts> pages) {
        List<PageFacts> ordered = pages.stream()
                .sorted(pageOrderComparator())
                .toList();

        long withFolio = pages.stream().filter(p -> p.entities().primaryFolio().isPresent()).count();
        long withOrden = pages.stream().filter(p -> p.entities().internalOrder().isPresent()).count();
        String fileName = extractOutputFileName(instruction).orElse("folios_sorted.pdf");
        String summary = "1 PDF with " + ordered.size() + " pages · folio ascending"
                + (withOrden > 0 ? " + internal order" : "")
                + " (" + withFolio + " with folio"
                + (withOrden > 0 ? ", " + withOrden + " with internal order" : "")
                + ")";

        return new OrganizationPlan(
                instruction,
                summary,
                "heuristic",
                List.of(toOperation(fileName, ordered, summary))
        );
    }

    private OrganizationPlan groupByFolio(
            String instruction,
            List<PageFacts> pages,
            boolean nameByPerson
    ) {
        Map<String, List<PageFacts>> groups = new LinkedHashMap<>();
        List<PageFacts> unknown = new ArrayList<>();

        for (PageFacts page : pages) {
            Optional<String> folio = page.entities().primaryFolio();
            if (folio.isPresent()) {
                groups.computeIfAbsent(folio.get(), ignored -> new ArrayList<>()).add(page);
            } else {
                unknown.add(page);
            }
        }

        Set<String> usedNames = new HashSet<>();
        List<CreatePdfOperation> operations = groups.entrySet().stream()
                .sorted(Map.Entry.comparingByKey(folioComparator()))
                .map(entry -> {
                    List<PageFacts> groupPages = sortPagesWithinFolio(entry.getValue());
                    String fileName = resolveGroupFileName(
                            nameByPerson,
                            entry.getKey(),
                            groupPages,
                            usedNames
                    );
                    String person = primaryPersonName(groupPages).orElse("");
                    String reason = "Folio " + entry.getKey()
                            + (person.isBlank() ? "" : " · " + person)
                            + " · " + groupPages.size() + " pages (internal order)";
                    return toOperation(fileName, groupPages, reason);
                })
                .collect(Collectors.toCollection(ArrayList::new));

        if (!unknown.isEmpty()) {
            operations.add(toOperation(
                    uniqueName("unfoliated", usedNames),
                    sortPagesWithinFolio(unknown),
                    "Pages with no folio detected"
            ));
        }

        return new OrganizationPlan(
                instruction,
                "One PDF per folio: " + groups.size() + " file(s)"
                        + (nameByPerson ? " named by person" : "")
                        + (unknown.isEmpty() ? "" : " + unfoliated"),
                "heuristic",
                operations
        );
    }

    private OrganizationPlan groupByExpediente(
            String instruction,
            List<PageFacts> pages,
            boolean nameByPerson
    ) {
        Map<String, List<PageFacts>> groups = new LinkedHashMap<>();
        List<PageFacts> unknown = new ArrayList<>();

        for (PageFacts page : pages) {
            Optional<String> exp = page.entities().primaryExpediente()
                    .or(() -> page.entities().primaryFolio());
            if (exp.isPresent()) {
                groups.computeIfAbsent(exp.get(), ignored -> new ArrayList<>()).add(page);
            } else {
                unknown.add(page);
            }
        }

        Set<String> usedNames = new HashSet<>();
        List<CreatePdfOperation> operations = groups.entrySet().stream()
                .sorted(Map.Entry.comparingByKey(folioComparator()))
                .map(entry -> {
                    List<PageFacts> groupPages = sortPagesWithinFolio(entry.getValue());
                    String fileName = resolveGroupFileName(
                            nameByPerson,
                            entry.getKey(),
                            groupPages,
                            usedNames
                    );
                    return toOperation(
                            fileName,
                            groupPages,
                            "Case file " + entry.getKey()
                    );
                })
                .collect(Collectors.toCollection(ArrayList::new));

        if (!unknown.isEmpty()) {
            operations.add(toOperation(
                    uniqueName("no_case_file", usedNames),
                    sortPagesWithinFolio(unknown),
                    "Pages with no case-file number"
            ));
        }

        return new OrganizationPlan(
                instruction,
                "Grouped by case file: " + groups.size() + " PDF(s)",
                "heuristic",
                operations
        );
    }

    private OrganizationPlan groupByDocumentType(String instruction, List<PageFacts> pages) {
        Map<String, List<PageFacts>> groups = new LinkedHashMap<>();
        List<PageFacts> unknown = new ArrayList<>();

        for (PageFacts page : pages) {
            if (page.entities().documentTypes().isEmpty()) {
                unknown.add(page);
            } else {
                String type = page.entities().documentTypes().get(0);
                groups.computeIfAbsent(type, ignored -> new ArrayList<>()).add(page);
            }
        }

        Set<String> usedNames = new HashSet<>();
        List<CreatePdfOperation> operations = groups.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> toOperation(
                        uniqueName(safe(entry.getKey()), usedNames),
                        sortPagesWithinFolio(entry.getValue()),
                        "Type: " + entry.getKey()
                ))
                .collect(Collectors.toCollection(ArrayList::new));

        if (!unknown.isEmpty()) {
            operations.add(toOperation(
                    uniqueName("other", usedNames),
                    sortPagesWithinFolio(unknown),
                    "No type detected"
            ));
        }

        return new OrganizationPlan(
                instruction,
                "Grouped by document type: " + operations.size() + " PDF(s)",
                "heuristic",
                operations
        );
    }

    private String resolveGroupFileName(
            boolean nameByPerson,
            String folioOrKey,
            List<PageFacts> groupPages,
            Set<String> usedNames
    ) {
        if (nameByPerson) {
            Optional<String> person = primaryPersonName(groupPages);
            if (person.isPresent()) {
                String base = safe(person.get());
                String preferredKey = (base + ".pdf").toLowerCase(Locale.ROOT);
                if (usedNames.contains(preferredKey)) {
                    return uniqueName(base + "_" + safe(folioOrKey), usedNames);
                }
                return uniqueName(base, usedNames);
            }
        }
        return uniqueName("folio_" + safe(folioOrKey), usedNames);
    }

    private static Optional<String> primaryPersonName(List<PageFacts> pages) {
        return pages.stream()
                .flatMap(page -> page.entities().names().stream())
                .filter(name -> name != null && !name.isBlank())
                .findFirst();
    }

    private static String uniqueName(String baseWithoutPdf, Set<String> usedNames) {
        String base = baseWithoutPdf.toLowerCase(Locale.ROOT).endsWith(".pdf")
                ? baseWithoutPdf.substring(0, baseWithoutPdf.length() - 4)
                : baseWithoutPdf;
        String candidate = PlanValidator.sanitizeFileName(base);
        String key = candidate.toLowerCase(Locale.ROOT);
        if (usedNames.add(key)) {
            return candidate;
        }
        int i = 2;
        while (true) {
            String next = PlanValidator.sanitizeFileName(base + "_" + i);
            if (usedNames.add(next.toLowerCase(Locale.ROOT))) {
                return next;
            }
            i++;
        }
    }

    private OrganizationPlan filterByText(
            String instruction,
            List<PageFacts> pages,
            String topic,
            String fileName,
            String reason
    ) {
        String needle = TextNormalizer.normalize(topic);
        List<PageFacts> matched = pages.stream()
                .filter(page -> TextNormalizer.normalize(page.text()).contains(needle)
                        || page.entities().folios().stream()
                        .anyMatch(f -> TextNormalizer.normalize(f).contains(needle))
                        || page.entities().expedienteNumbers().stream()
                        .anyMatch(f -> TextNormalizer.normalize(f).contains(needle)))
                .toList();

        if (matched.isEmpty()) {
            return new OrganizationPlan(
                    instruction,
                    "No pages found for: " + topic,
                    "heuristic",
                    List.of()
            );
        }

        return new OrganizationPlan(
                instruction,
                reason + " (" + matched.size() + " pages)",
                "heuristic",
                List.of(toOperation(fileName, sortPagesWithinFolio(matched), reason))
        );
    }

    private OrganizationPlan singlePdf(
            String instruction,
            List<PageFacts> pages,
            String fileName,
            String summary
    ) {
        String resolved = extractOutputFileName(instruction).orElse(fileName);
        return new OrganizationPlan(
                instruction,
                summary,
                "heuristic",
                List.of(toOperation(resolved, sortPagesWithinFolio(pages), summary))
        );
    }

    private CreatePdfOperation toOperation(String fileName, List<PageFacts> pages, String reason) {
        List<SourcePageRef> refs = pages.stream()
                .map(page -> new SourcePageRef(page.documentId(), page.pageNumber()))
                .toList();
        return new CreatePdfOperation(fileName, refs, reason);
    }

    private List<PageFacts> sortPagesWithinFolio(List<PageFacts> pages) {
        return pages.stream()
                .sorted(Comparator
                        .comparingInt((PageFacts page) -> page.entities().internalOrder().orElse(Integer.MAX_VALUE))
                        .thenComparingInt(PageFacts::pageNumber))
                .toList();
    }

    private static Comparator<PageFacts> pageOrderComparator() {
        return Comparator
                .comparing(
                        (PageFacts page) -> page.entities().primaryFolio().orElse("~zzz"),
                        folioComparator()
                )
                .thenComparingInt(page -> page.entities().internalOrder().orElse(Integer.MAX_VALUE))
                .thenComparingInt(PageFacts::pageNumber);
    }

    static Comparator<String> folioComparator() {
        return (a, b) -> {
            int byLast = Long.compare(lastNumber(a), lastNumber(b));
            if (byLast != 0) {
                return byLast;
            }
            return a.compareToIgnoreCase(b);
        };
    }

    static long lastNumber(String value) {
        if (value == null) {
            return Long.MAX_VALUE;
        }
        Matcher matcher = Pattern.compile("(\\d+)").matcher(value);
        long last = Long.MAX_VALUE;
        boolean found = false;
        while (matcher.find()) {
            found = true;
            last = Long.parseLong(matcher.group(1));
        }
        return found ? last : Long.MAX_VALUE;
    }

    private static Optional<String> extractQuoted(String instruction) {
        if (instruction == null) {
            return Optional.empty();
        }
        Matcher matcher = QUOTED.matcher(instruction);
        if (matcher.find()) {
            return Optional.of(matcher.group(1).trim());
        }
        return Optional.empty();
    }

    static Optional<String> extractOutputFileName(String instruction) {
        if (instruction == null || instruction.isBlank()) {
            return Optional.empty();
        }

        Pattern named = Pattern.compile(
                "(?i)(?:llama(?:r)?|nombra(?:r)?|ll[aá]male|llamalo|archivo(?:\\s+generado)?|pdf)"
                        + "[^\"'“”]{0,40}[\"'“”]([^\"'“”]{1,80})[\"'“”]"
        );
        Matcher namedMatcher = named.matcher(instruction);
        if (namedMatcher.find()) {
            return Optional.of(PlanValidator.sanitizeFileName(namedMatcher.group(1).trim()));
        }

        String normalized = TextNormalizer.normalize(instruction);
        if (containsAny(normalized, "llama", "nombra", "archivo generado", "llamalo", "llamale")) {
            Optional<String> quoted = extractQuoted(instruction);
            if (quoted.isPresent()) {
                return Optional.of(PlanValidator.sanitizeFileName(quoted.get()));
            }
        }

        return Optional.empty();
    }

    private static Optional<String> extractFolioTarget(String instruction) {
        if (instruction == null) {
            return Optional.empty();
        }
        Matcher matcher = FOLIO_TARGET.matcher(instruction);
        if (matcher.find()) {
            return Optional.of(matcher.group(1).trim());
        }
        return Optional.empty();
    }

    private static Optional<String> extractTopic(String instruction) {
        String normalized = TextNormalizer.normalize(instruction);
        if (normalized.contains("contrato")) {
            return Optional.of("contrato");
        }
        return Optional.empty();
    }

    private static boolean containsAny(String text, String... needles) {
        for (String needle : needles) {
            if (text.contains(TextNormalizer.normalize(needle))) {
                return true;
            }
        }
        return false;
    }

    private static String safe(String value) {
        return PlanValidator.sanitizeFileName(value)
                .replace(".pdf", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("\\s+", "_");
    }

    /**
     * Interpretación explícita de la instrucción para no mezclar "un pdf" con "un pdf por cada folio".
     */
    record Intent(
            boolean splitByFolio,
            boolean splitByExpediente,
            boolean splitByType,
            boolean combineAll,
            boolean folioRelated,
            boolean wantsSort,
            boolean wantsSingle,
            boolean nameByPerson
    ) {
        static Intent from(String normalized) {
            boolean splitByFolio = containsAny(normalized,
                    "por cada folio",
                    "pdf por cada folio",
                    "un pdf por cada folio",
                    "un archivo por cada folio",
                    "un pdf por folio",
                    "archivo por folio",
                    "uno por folio",
                    "una por folio",
                    "separa por folio",
                    "separar por folio",
                    "separalos por folio",
                    "separarlos por folio",
                    "divide por folio",
                    "dividir por folio",
                    "agrupa por folio",
                    "agrupar por folio",
                    "cada folio en",
                    "un expediente por folio",
                    "one pdf per folio",
                    "pdf per folio",
                    "split by folio",
                    "separate by folio",
                    "group by folio",
                    "one file per folio"
            );

            boolean splitByExpediente = containsAny(normalized,
                    "por cada expediente",
                    "un pdf por expediente",
                    "pdf por cada expediente",
                    "agrupa por expediente",
                    "agrupar por expediente",
                    "separa por expediente",
                    "one pdf per case",
                    "one pdf per case file",
                    "group by case",
                    "group by case file",
                    "split by case",
                    "separate by case file"
            );

            boolean splitByType = containsAny(normalized,
                    "por tipo", "tipo de documento", "por cada tipo",
                    "by type", "document type", "per type", "group by type"
            );

            boolean combineAll = containsAny(normalized,
                    "combina", "une", "unir", "todo junto", "mezcla", "fusiona",
                    "combine", "merge", "all together", "single file with all"
            );

            boolean folioRelated = containsAny(normalized,
                    "folio", "folios", "numero de folio", "número de folio"
            );

            boolean wantsSort = containsAny(normalized,
                    "ordena", "ordenar", "ordenados", "ordenalos", "ordenarlos",
                    "acomoda", "acomodar", "acomodados", "acomodalos",
                    "menor a mayor", "ascendente", "orden interno", "numero interno",
                    "número interno",
                    "sort", "sorted", "ascending", "internal order", "lowest to highest"
            );

            // "one pdf" counts as single only when not asking to split.
            boolean wantsSingle = !splitByFolio && !splitByExpediente && containsAny(normalized,
                    "un solo pdf", "un unico pdf", "un único pdf", "solo un pdf",
                    "todo en un pdf", "todo en un archivo", "un unico archivo", "un solo archivo",
                    "one pdf", "a single pdf", "only one pdf", "everything in one pdf"
            );

            boolean nameByPerson = containsAny(normalized,
                    "nombre de la persona",
                    "nombre del titular",
                    "nombre del cliente",
                    "nombre de quien",
                    "llamarse como el nombre",
                    "llame como el nombre",
                    "llamarse con el nombre",
                    "nombre de la persona que",
                    "por el nombre",
                    "con el nombre de",
                    "como el nombre",
                    "named by person",
                    "person name",
                    "by the person name",
                    "using the name"
            );

            return new Intent(
                    splitByFolio,
                    splitByExpediente,
                    splitByType,
                    combineAll,
                    folioRelated,
                    wantsSort,
                    wantsSingle,
                    nameByPerson
            );
        }

        /** Un solo PDF ordenado: pide orden/un-solo + folio, y NO pide separar. */
        boolean singleSortedByFolio() {
            if (splitByFolio || splitByExpediente) {
                return false;
            }
            return folioRelated && (wantsSingle || wantsSort);
        }
    }
}
