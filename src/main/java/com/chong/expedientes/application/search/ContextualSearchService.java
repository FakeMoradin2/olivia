package com.chong.expedientes.application.search;

import com.chong.expedientes.application.detection.EntityDetector;
import com.chong.expedientes.application.organize.PageInventoryBuilder;
import com.chong.expedientes.application.organize.PlanSanitizer;
import com.chong.expedientes.domain.model.IndexedDocument;
import com.chong.expedientes.domain.model.PageFacts;
import com.chong.expedientes.domain.model.SearchHit;
import com.chong.expedientes.infrastructure.ai.OllamaClient;
import com.chong.expedientes.util.TextNormalizer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Búsqueda por contexto: la IA interpreta lo que recuerdas y propone términos/páginas.
 * Si Ollama no está, hace una búsqueda amplia por palabras del contexto.
 */
public class ContextualSearchService {

    private static final String SYSTEM = """
            You are a document search assistant. You are NOT a chatbot.
            The user does not remember the exact word; they describe a context.
            Reply with JSON ONLY:
            {
              "interpretation": "what you think they are looking for",
              "keywords": ["term1", "term2", "short phrase"],
              "pages": [
                {"documentId":"D0","pageNumber":3,"reason":"why it matches"}
              ]
            }
            Rules:
            - Use ONLY documentId values from the catalog (D0, D1...).
            - keywords: 3 to 12 useful terms to find the document (names, folios, types, synonyms).
            - pages: up to 25 most relevant catalog pages.
            - Do not invent pages outside the catalog.
            - Write interpretation and reason in English.
            """;

    private static final Pattern KEYWORD = Pattern.compile(
            "\"keywords\"\\s*:\\s*\\[(.*?)]", Pattern.CASE_INSENSITIVE | Pattern.DOTALL
    );
    private static final Pattern STRING = Pattern.compile("\"((?:\\\\.|[^\"\\\\])*)\"");
    private static final Pattern PAGE = Pattern.compile(
            "\"documentId\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"\\s*,\\s*\"pageNumber\"\\s*:\\s*(\\d+)"
                    + "(?:\\s*,\\s*\"reason\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\")?"
                    + "|\"pageNumber\"\\s*:\\s*(\\d+)\\s*,\\s*\"documentId\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\""
                    + "(?:\\s*,\\s*\"reason\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\")?",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern INTERPRETATION = Pattern.compile(
            "\"interpretation\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"", Pattern.CASE_INSENSITIVE
    );

    private final InMemorySearchIndex searchIndex;
    private final OllamaClient ollamaClient;
    private final PageInventoryBuilder inventoryBuilder;
    private final PlanSanitizer sanitizer;

    public ContextualSearchService(InMemorySearchIndex searchIndex) {
        this(searchIndex, OllamaClient.shared(), new PageInventoryBuilder(new EntityDetector()), new PlanSanitizer());
    }

    ContextualSearchService(
            InMemorySearchIndex searchIndex,
            OllamaClient ollamaClient,
            PageInventoryBuilder inventoryBuilder,
            PlanSanitizer sanitizer
    ) {
        this.searchIndex = searchIndex;
        this.ollamaClient = ollamaClient;
        this.inventoryBuilder = inventoryBuilder;
        this.sanitizer = sanitizer;
    }

    public boolean isAiAvailable() {
        return ollamaClient.isAvailable();
    }

    public ContextualSearchResult search(String context) {
        String trimmed = context == null ? "" : context.trim();
        if (trimmed.isBlank()) {
            return ContextualSearchResult.empty("Enter a context or what you remember.");
        }

        List<IndexedDocument> documents = searchIndex.documents();
        if (documents.isEmpty()) {
            return ContextualSearchResult.empty("No indexed documents.");
        }

        if (!ollamaClient.isAvailable()) {
            List<SearchHit> fallback = searchIndex.searchAny(TextNormalizer.tokenize(trimmed));
            return new ContextualSearchResult(
                    "Broad local search (AI unavailable)",
                    "heuristic",
                    fallback
            );
        }

        List<PageFacts> pages = inventoryBuilder.build(documents);
        Map<String, String> aliasToId = sanitizer.buildAliases(documents);
        Map<String, String> idToAlias = new LinkedHashMap<>();
        aliasToId.forEach((alias, id) -> idToAlias.put(id, alias));

        String catalog = inventoryBuilder.toCompactCatalog(pages, 220, idToAlias);
        String user = """
                User context (may be imprecise):
                %s
                
                Allowed documentId values: %s
                
                Catalog (documentId|file|page|fields|snippet):
                %s
                """.formatted(trimmed, String.join(", ", aliasToId.keySet()), catalog);

        Optional<String> json = ollamaClient.chatJson(SYSTEM, user);
        if (json.isEmpty()) {
            List<SearchHit> fallback = searchIndex.searchAny(TextNormalizer.tokenize(trimmed));
            return new ContextualSearchResult(
                    "AI did not respond; used broad local search",
                    "heuristic-fallback",
                    fallback
            );
        }

        ParsedAi parsed = parseAi(json.get(), aliasToId);
        LinkedHashMap<String, SearchHit> merged = new LinkedHashMap<>();

        for (String keyword : parsed.keywords()) {
            for (SearchHit hit : searchIndex.search(keyword)) {
                merged.putIfAbsent(hit.documentId() + "#" + hit.pageNumber(), hit);
            }
            for (SearchHit hit : searchIndex.searchAny(List.of(keyword))) {
                merged.putIfAbsent(hit.documentId() + "#" + hit.pageNumber(), withPrefix(hit, "AI·term"));
            }
        }

        for (AiPageRef page : parsed.pages()) {
            searchIndex.hitFor(page.documentId(), page.pageNumber(), page.reason())
                    .ifPresent(hit -> merged.put(
                            hit.documentId() + "#" + hit.pageNumber(),
                            withPrefix(hit, page.reason().isBlank() ? "IA" : "IA: " + page.reason())
                    ));
        }

        if (merged.isEmpty()) {
            for (SearchHit hit : searchIndex.searchAny(TextNormalizer.tokenize(trimmed))) {
                merged.putIfAbsent(hit.documentId() + "#" + hit.pageNumber(), hit);
            }
        }

        String interpretation = parsed.interpretation().isBlank()
                ? "AI-suggested results"
                : parsed.interpretation();

        return new ContextualSearchResult(interpretation, "ollama:" + ollamaClient.model(), List.copyOf(merged.values()));
    }

    private static SearchHit withPrefix(SearchHit hit, String prefix) {
        String snippet = hit.snippet() == null ? "" : hit.snippet();
        String labeled = prefix == null || prefix.isBlank()
                ? snippet
                : "[" + prefix + "] " + snippet;
        if (labeled.length() > 220) {
            labeled = labeled.substring(0, 217) + "…";
        }
        return new SearchHit(hit.documentId(), hit.fileName(), hit.path(), hit.pageNumber(), labeled);
    }

    private ParsedAi parseAi(String json, Map<String, String> aliasToId) {
        String interpretation = unescape(firstGroup(INTERPRETATION, json).orElse(""));
        List<String> keywords = new ArrayList<>();
        Matcher kwBlock = KEYWORD.matcher(json);
        if (kwBlock.find()) {
            Matcher strings = STRING.matcher(kwBlock.group(1));
            while (strings.find()) {
                String value = unescape(strings.group(1)).trim();
                if (!value.isBlank()) {
                    keywords.add(value);
                }
            }
        }

        List<AiPageRef> pages = new ArrayList<>();
        Matcher pageMatcher = PAGE.matcher(json);
        while (pageMatcher.find()) {
            String rawId;
            int pageNumber;
            String reason;
            if (pageMatcher.group(1) != null) {
                rawId = unescape(pageMatcher.group(1));
                pageNumber = Integer.parseInt(pageMatcher.group(2));
                reason = unescape(pageMatcher.group(3) == null ? "" : pageMatcher.group(3));
            } else {
                pageNumber = Integer.parseInt(pageMatcher.group(4));
                rawId = unescape(pageMatcher.group(5));
                reason = unescape(pageMatcher.group(6) == null ? "" : pageMatcher.group(6));
            }
            String mapped = aliasToId.getOrDefault(rawId.toUpperCase(Locale.ROOT), rawId);
            pages.add(new AiPageRef(mapped, pageNumber, reason));
        }

        // Si la IA no dio keywords, deriva algunas del interpretation + contexto no aplica aquí.
        return new ParsedAi(interpretation, List.copyOf(keywords), List.copyOf(pages));
    }

    private static Optional<String> firstGroup(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        if (matcher.find()) {
            return Optional.of(matcher.group(1));
        }
        return Optional.empty();
    }

    private static String unescape(String value) {
        return value
                .replace("\\n", " ")
                .replace("\\t", " ")
                .replace("\\\"", "\"")
                .replace("\\\\", "\\");
    }

    public record ContextualSearchResult(
            String interpretation,
            String engine,
            List<SearchHit> hits
    ) {
        public ContextualSearchResult {
            interpretation = interpretation == null ? "" : interpretation;
            engine = engine == null ? "" : engine;
            hits = hits == null ? List.of() : List.copyOf(hits);
        }

        static ContextualSearchResult empty(String message) {
            return new ContextualSearchResult(message, "none", List.of());
        }
    }

    private record ParsedAi(String interpretation, List<String> keywords, List<AiPageRef> pages) {
    }

    private record AiPageRef(String documentId, int pageNumber, String reason) {
    }
}
