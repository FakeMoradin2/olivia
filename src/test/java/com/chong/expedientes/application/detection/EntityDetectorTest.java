package com.chong.expedientes.application.detection;

import com.chong.expedientes.domain.model.DetectedEntities;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EntityDetectorTest {

    private final EntityDetector detector = new EntityDetector();

    @Test
    void detect_findsFolioRfcDateAndType() {
        String text = """
                Expediente: EXP-2024/15
                Folio: 0042
                RFC: XAXX010101000
                Fecha: 15/03/2024
                Contrato de prestación de servicios
                """;

        DetectedEntities entities = detector.detect(text);

        assertTrue(entities.folios().stream().anyMatch(f -> f.contains("42") || f.contains("0042")));
        assertTrue(entities.rfcs().contains("XAXX010101000"));
        assertTrue(entities.dates().contains("15/03/2024"));
        assertTrue(entities.documentTypes().contains("contrato"));
    }

    @Test
    void detect_prefersNumeroDeFolioOverPosicionActual() {
        String text = """
                DOCUMENTO DE PRUEBA EXP-2026-1012
                PDF sintetico para validar ordenamiento, agrupacion y separacion por folio
                Posicion actual: 1/100
                Comprobante de domicilio
                NUMERO DE FOLIO: EXP-2026-1012
                ORDEN INTERNO: 4 de 5
                """;

        DetectedEntities entities = detector.detect(text);

        assertEquals(java.util.List.of("EXP-2026-1012"), entities.folios());
        assertEquals("EXP-2026-1012", entities.primaryFolio().orElseThrow());
        assertEquals(4, entities.internalOrder().orElseThrow());
    }
}
