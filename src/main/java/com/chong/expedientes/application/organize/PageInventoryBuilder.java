package com.chong.expedientes.application.organize;

import com.chong.expedientes.application.detection.EntityDetector;
import com.chong.expedientes.domain.model.IndexedDocument;
import com.chong.expedientes.domain.model.PageContent;
import com.chong.expedientes.domain.model.PageFacts;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class PageInventoryBuilder {

    private final EntityDetector detector;

    public PageInventoryBuilder(EntityDetector detector) {
        this.detector = detector;
    }

    public List<PageFacts> build(List<IndexedDocument> documents) {
        List<PageFacts> pages = new ArrayList<>();
        for (IndexedDocument document : documents) {
            for (PageContent page : document.pages()) {
                pages.add(new PageFacts(
                        document.documentId(),
                        document.fileName(),
                        document.path(),
                        page.pageNumber(),
                        page.text() == null ? "" : page.text(),
                        page.source(),
                        detector.detect(page.text())
                ));
            }
        }
        return List.copyOf(pages);
    }

    /**
     * Inventario compacto para enviar al LLM (evita saturar contexto).
     */
    public String toCompactCatalog(List<PageFacts> pages, int maxPages) {
        return toCompactCatalog(pages, maxPages, null);
    }

    /**
     * @param aliasByDocumentId mapa UUID → alias corto (D0, D1…). Si es null, usa el UUID.
     */
    public String toCompactCatalog(
            List<PageFacts> pages,
            int maxPages,
            Map<String, String> aliasByDocumentId
    ) {
        StringBuilder sb = new StringBuilder();
        int limit = Math.min(pages.size(), maxPages);
        for (int i = 0; i < limit; i++) {
            PageFacts page = pages.get(i);
            String id = page.documentId();
            if (aliasByDocumentId != null) {
                id = aliasByDocumentId.getOrDefault(page.documentId(), page.documentId());
            }
            sb.append(id).append('|')
                    .append(page.fileName()).append('|')
                    .append("p").append(page.pageNumber()).append('|')
                    .append("folio=").append(page.entities().primaryFolio().orElse("-")).append('|')
                    .append("exp=").append(page.entities().primaryExpediente().orElse("-")).append('|')
                    .append("rfc=").append(page.entities().rfcs().stream().findFirst().orElse("-")).append('|')
                    .append("tipo=").append(String.join(",", page.entities().documentTypes())).append('|')
                    .append(page.shortSnippet(90))
                    .append('\n');
        }
        if (pages.size() > maxPages) {
            sb.append("... (").append(pages.size() - maxPages).append(" páginas más omitidas)\n");
        }
        return sb.toString();
    }
}
