package com.chong.expedientes.util;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TextNormalizerTest {

    @Test
    void normalize_removesAccentsAndLowercases() {
        assertEquals("jose perez", TextNormalizer.normalize("José Pérez"));
    }

    @Test
    void tokenize_splitsWords() {
        assertEquals(
                List.of("clausula", "quinta", "123"),
                TextNormalizer.tokenize("Cláusula quinta #123")
        );
    }
}
