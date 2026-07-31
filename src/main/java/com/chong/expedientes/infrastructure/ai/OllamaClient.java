package com.chong.expedientes.infrastructure.ai;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;

/**
 * Cliente mínimo para Ollama local. Solo se usa al generar planes.
 */
public class OllamaClient {

    private final String baseUrl;
    private final String model;
    private final HttpClient httpClient;

    public OllamaClient() {
        this("http://127.0.0.1:11434", resolveDefaultModel());
    }

    public OllamaClient(String baseUrl, String model) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.model = model;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .build();
    }

    public boolean isAvailable() {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/api/tags"))
                    .timeout(Duration.ofSeconds(2))
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            return response.statusCode() == 200;
        } catch (IOException | InterruptedException exception) {
            if (exception instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return false;
        }
    }

    public Optional<String> chatJson(String systemPrompt, String userPrompt) {
        String body = """
                {
                  "model": %s,
                  "stream": false,
                  "format": "json",
                  "options": { "temperature": 0.1 },
                  "messages": [
                    {"role":"system","content":%s},
                    {"role":"user","content":%s}
                  ]
                }
                """.formatted(
                jsonString(model),
                jsonString(systemPrompt),
                jsonString(userPrompt)
        );

        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/api/chat"))
                    .timeout(Duration.ofMinutes(3))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = httpClient.send(
                    request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
            );
            if (response.statusCode() != 200) {
                return Optional.empty();
            }
            return extractMessageContent(response.body());
        } catch (IOException | InterruptedException exception) {
            if (exception instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return Optional.empty();
        }
    }

    public String model() {
        return model;
    }

    private static Optional<String> extractMessageContent(String json) {
        // Extracción simple sin dependencia JSON: "content":"...."} anidado.
        String marker = "\"content\":";
        int idx = json.lastIndexOf(marker);
        if (idx < 0) {
            return Optional.empty();
        }
        int start = json.indexOf('"', idx + marker.length());
        if (start < 0) {
            return Optional.empty();
        }
        StringBuilder sb = new StringBuilder();
        boolean escape = false;
        for (int i = start + 1; i < json.length(); i++) {
            char c = json.charAt(i);
            if (escape) {
                if (c == 'n') {
                    sb.append('\n');
                } else if (c == 't') {
                    sb.append('\t');
                } else if (c == 'r') {
                    sb.append('\r');
                } else if (c == '"') {
                    sb.append('"');
                } else if (c == '\\') {
                    sb.append('\\');
                } else {
                    sb.append(c);
                }
                escape = false;
                continue;
            }
            if (c == '\\') {
                escape = true;
                continue;
            }
            if (c == '"') {
                break;
            }
            sb.append(c);
        }
        String content = sb.toString().trim();
        return content.isBlank() ? Optional.empty() : Optional.of(content);
    }

    private static String jsonString(String value) {
        String escaped = value
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
        return "\"" + escaped + "\"";
    }

    private static String resolveDefaultModel() {
        String env = System.getenv("EXPEDIENTES_OLLAMA_MODEL");
        if (env != null && !env.isBlank()) {
            return env.trim();
        }
        return "qwen3:8b";
    }
}
