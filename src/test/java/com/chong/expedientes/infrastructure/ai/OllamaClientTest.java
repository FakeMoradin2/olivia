package com.chong.expedientes.infrastructure.ai;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class OllamaClientTest {

    @Test
    void parseKeepAlive_supportsSecondsMinutesAndZero() {
        assertEquals(Duration.ofMinutes(2), OllamaClient.parseKeepAlive(null));
        assertEquals(Duration.ofSeconds(90), OllamaClient.parseKeepAlive("90"));
        assertEquals(Duration.ofSeconds(45), OllamaClient.parseKeepAlive("45s"));
        assertEquals(Duration.ofMinutes(3), OllamaClient.parseKeepAlive("3m"));
        assertEquals(Duration.ZERO, OllamaClient.parseKeepAlive("0"));
    }

    @Test
    void unload_returnsFalseWhenOllamaIsDown() {
        OllamaClient client = new OllamaClient("http://127.0.0.1:9", "stub-model", Duration.ZERO);
        assertFalse(client.unload());
        client.shutdown();
    }
}
