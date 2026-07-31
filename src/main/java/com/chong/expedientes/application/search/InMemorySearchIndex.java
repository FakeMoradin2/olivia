package com.chong.expedientes.application.search;

import com.chong.expedientes.domain.model.IndexedDocument;
import com.chong.expedientes.domain.model.PageContent;
import com.chong.expedientes.domain.model.SearchHit;
import com.chong.expedientes.util.TextNormalizer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Índice invertido en memoria: token → páginas donde aparece.
 * Las frases se verifican sobre el texto normalizado de la página.
 */
public class InMemorySearchIndex {

    private final Map<String, IndexedDocument> documents = new LinkedHashMap<>();
    private final Map<String, Set<PageRef>> inverted = new HashMap<>();
    private final Map<PageRef, String> normalizedPageText = new HashMap<>();

    public synchronized void index(IndexedDocument document) {
        remove(document.documentId());
        documents.put(document.documentId(), document);

        for (PageContent page : document.pages()) {
            PageRef ref = new PageRef(document.documentId(), page.pageNumber());
            String normalized = TextNormalizer.normalize(page.text());
            normalizedPageText.put(ref, normalized);

            for (String token : TextNormalizer.tokenize(page.text())) {
                inverted.computeIfAbsent(token, ignored -> new HashSet<>()).add(ref);
            }
        }
    }

    public synchronized void remove(String documentId) {
        IndexedDocument removed = documents.remove(documentId);
        if (removed == null) {
            return;
        }

        inverted.values().forEach(refs -> refs.removeIf(ref -> ref.documentId().equals(documentId)));
        inverted.entrySet().removeIf(entry -> entry.getValue().isEmpty());
        normalizedPageText.keySet().removeIf(ref -> ref.documentId().equals(documentId));
    }

    public synchronized void clear() {
        documents.clear();
        inverted.clear();
        normalizedPageText.clear();
    }

    public synchronized List<IndexedDocument> documents() {
        return List.copyOf(documents.values());
    }

    public synchronized int documentCount() {
        return documents.size();
    }

    public synchronized List<SearchHit> search(String query) {
        String normalizedQuery = TextNormalizer.normalize(query);
        if (normalizedQuery.isBlank()) {
            return List.of();
        }

        List<String> tokens = TextNormalizer.tokenize(query);
        if (tokens.isEmpty()) {
            return List.of();
        }

        Set<PageRef> candidates = null;
        for (String token : tokens) {
            Set<PageRef> refs = inverted.getOrDefault(token, Set.of());
            if (candidates == null) {
                candidates = new HashSet<>(refs);
            } else {
                candidates.retainAll(refs);
            }
            if (candidates.isEmpty()) {
                return List.of();
            }
        }

        List<SearchHit> hits = new ArrayList<>();
        for (PageRef ref : candidates) {
            String pageText = normalizedPageText.getOrDefault(ref, "");
            if (!pageText.contains(normalizedQuery)) {
                continue;
            }

            IndexedDocument document = documents.get(ref.documentId());
            if (document == null) {
                continue;
            }

            hits.add(toHit(document, ref, normalizedQuery));
        }

        return sortHits(hits);
    }

    /**
     * Búsqueda amplia: une páginas que contengan cualquiera de los términos (ranking por coincidencias).
     */
    public synchronized List<SearchHit> searchAny(List<String> terms) {
        if (terms == null || terms.isEmpty()) {
            return List.of();
        }

        List<String> normalizedTerms = terms.stream()
                .map(TextNormalizer::normalize)
                .filter(term -> !term.isBlank())
                .distinct()
                .toList();
        if (normalizedTerms.isEmpty()) {
            return List.of();
        }

        Map<PageRef, Integer> scores = new HashMap<>();
        Map<PageRef, String> matchedTerm = new HashMap<>();

        for (String term : normalizedTerms) {
            List<String> tokens = TextNormalizer.tokenize(term);
            Set<PageRef> refsForTerm = new HashSet<>();
            if (tokens.isEmpty()) {
                continue;
            }
            if (tokens.size() == 1) {
                refsForTerm.addAll(inverted.getOrDefault(tokens.get(0), Set.of()));
            } else {
                Set<PageRef> intersection = null;
                for (String token : tokens) {
                    Set<PageRef> refs = inverted.getOrDefault(token, Set.of());
                    if (intersection == null) {
                        intersection = new HashSet<>(refs);
                    } else {
                        intersection.retainAll(refs);
                    }
                }
                if (intersection != null) {
                    refsForTerm.addAll(intersection);
                }
            }

            for (PageRef ref : refsForTerm) {
                String pageText = normalizedPageText.getOrDefault(ref, "");
                if (!pageText.contains(term) && tokens.stream().noneMatch(pageText::contains)) {
                    continue;
                }
                scores.merge(ref, 1, Integer::sum);
                matchedTerm.putIfAbsent(ref, term);
            }
        }

        List<SearchHit> hits = new ArrayList<>();
        for (Map.Entry<PageRef, Integer> entry : scores.entrySet()) {
            PageRef ref = entry.getKey();
            IndexedDocument document = documents.get(ref.documentId());
            if (document == null) {
                continue;
            }
            String term = matchedTerm.getOrDefault(ref, normalizedTerms.get(0));
            hits.add(toHit(document, ref, term));
        }

        hits.sort((a, b) -> {
            int scoreA = scores.getOrDefault(new PageRef(a.documentId(), a.pageNumber()), 0);
            int scoreB = scores.getOrDefault(new PageRef(b.documentId(), b.pageNumber()), 0);
            if (scoreA != scoreB) {
                return Integer.compare(scoreB, scoreA);
            }
            int byName = a.fileName().compareToIgnoreCase(b.fileName());
            if (byName != 0) {
                return byName;
            }
            return Integer.compare(a.pageNumber(), b.pageNumber());
        });

        return Collections.unmodifiableList(hits);
    }

    public synchronized Optional<SearchHit> hitFor(String documentId, int pageNumber, String highlight) {
        IndexedDocument document = documents.get(documentId);
        if (document == null || pageNumber < 1 || pageNumber > document.pageCount()) {
            return Optional.empty();
        }
        PageRef ref = new PageRef(documentId, pageNumber);
        String pageText = normalizedPageText.getOrDefault(ref, "");
        String needle = TextNormalizer.normalize(highlight == null ? "" : highlight);
        if (needle.isBlank()) {
            needle = pageText.length() > 40 ? pageText.substring(0, 40) : pageText;
        }
        return Optional.of(toHit(document, ref, needle));
    }

    private SearchHit toHit(IndexedDocument document, PageRef ref, String normalizedQuery) {
        String pageText = normalizedPageText.getOrDefault(ref, "");
        return new SearchHit(
                document.documentId(),
                document.fileName(),
                document.path(),
                ref.pageNumber(),
                buildSnippet(pageText, normalizedQuery)
        );
    }

    private static List<SearchHit> sortHits(List<SearchHit> hits) {
        hits.sort((a, b) -> {
            int byName = a.fileName().compareToIgnoreCase(b.fileName());
            if (byName != 0) {
                return byName;
            }
            return Integer.compare(a.pageNumber(), b.pageNumber());
        });
        return Collections.unmodifiableList(hits);
    }

    private static String buildSnippet(String normalizedPageText, String normalizedQuery) {
        if (normalizedPageText == null || normalizedPageText.isBlank()) {
            return "";
        }

        String compact = normalizedPageText.replaceAll("\\s+", " ").trim();
        int index = compact.indexOf(normalizedQuery);
        if (index < 0) {
            return compact.length() <= 140 ? compact : compact.substring(0, 140) + "…";
        }

        int start = Math.max(0, index - 45);
        int end = Math.min(compact.length(), index + normalizedQuery.length() + 55);
        String snippet = compact.substring(start, end).trim();
        if (start > 0) {
            snippet = "…" + snippet;
        }
        if (end < compact.length()) {
            snippet = snippet + "…";
        }
        return snippet;
    }

    private record PageRef(String documentId, int pageNumber) {
    }
}
