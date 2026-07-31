package com.chong.expedientes.application.organize;

import com.chong.expedientes.domain.model.OrganizationPlan;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlanJsonParserTest {

    @Test
    void parse_readsOperations() {
        String json = """
                {
                  "summary": "Dos expedientes",
                  "operations": [
                    {
                      "outputFileName": "folio_1.pdf",
                      "reason": "Folio 1",
                      "pages": [
                        {"documentId":"abc","pageNumber":1},
                        {"documentId":"abc","pageNumber":2}
                      ]
                    }
                  ]
                }
                """;

        Optional<OrganizationPlan> plan = new PlanJsonParser().parse("instr", json, "ollama");
        assertTrue(plan.isPresent());
        assertEquals("Dos expedientes", plan.get().summary());
        assertEquals(1, plan.get().operations().size());
        assertEquals(2, plan.get().operations().get(0).pages().size());
    }
}
