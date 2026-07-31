package com.chong.expedientes.infrastructure.ai;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Cliente mínimo para Ollama local.
 * Carga el modelo solo al usarlo y lo descarga de RAM tras inactividad (o al cerrar la app).
 */
public class OllamaClient {

    private static final OllamaClient SHARED = new OllamaClient();

    private final String baseUrl;
    private final String model;
    private final Duration keepAlive;
    private final HttpClient httpClient;
    private final ScheduledExecutorService scheduler;
    private final AtomicBoolean closed = new AtomicBoolean(false);

    private ScheduledFuture<?> pendingUnload;

    public OllamaClient() {
        this("http://127.0.0.1:11434", resolveDefaultModel(), resolveKeepAlive());
    }

    public OllamaClient(String baseUrl, String model) {
        this(baseUrl, model, resolveKeepAlive());
    }

    public OllamaClient(String baseUrl, String model, Duration keepAlive) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.model = model;
        this.keepAlive = keepAlive == null ? Duration.ofMinutes(2) : keepAlive;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .build();
        this.scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "ollama-idle-unload");
            thread.setDaemon(true);
            return thread;
        });
    }

    /** Instancia compartida (Organizar + Búsqueda) para un solo ciclo de vida del modelo. */
    public static OllamaClient shared() {
        return SHARED;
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
        if (closed.get()) {
            return Optional.empty();
        }

        cancelPendingUnload();

        String body = """
                {
                  "model": %s,
                  "stream": false,
                  "format": "json",
                  "keep_alive": %s,
                  "options": { "temperature": 0.1 },
                  "messages": [
                    {"role":"system","content":%s},
                    {"role":"user","content":%s}
                  ]
                }
                """.formatted(
                jsonString(model),
                keepAliveJsonValue(),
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
                scheduleUnload();
                return Optional.empty();
            }
            Optional<String> content = extractMessageContent(response.body());
            scheduleUnload();
            return content;
        } catch (IOException | InterruptedException exception) {
            if (exception instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            scheduleUnload();
            return Optional.empty();
        }
    }

    /**
     * Descarga el modelo de RAM en Ollama ({@code keep_alive: 0}).
     * No afecta a documentos ni a la app; solo libera memoria del modelo.
     */
    public synchronized boolean unload() {
        if (closed.get()) {
            return false;
        }
        cancelPendingUnload();
        String body = """
                {
                  "model": %s,
                  "keep_alive": 0
                }
                """.formatted(jsonString(model));
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/api/generate"))
                    .timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = httpClient.send(
                    request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
            );
            boolean ok = response.statusCode() == 200;
            return ok;
        } catch (IOException | InterruptedException exception) {
            if (exception instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return false;
        }
    }

    /** Libera el modelo y detiene el programador de inactividad. */
    public void shutdown() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        cancelPendingUnload();
        try {
            unloadInternalIgnoringClosed();
        } finally {
            scheduler.shutdownNow();
        }
    }

    public String model() {
        return model;
    }

    public Duration keepAlive() {
        return keepAlive;
    }

    private void scheduleUnload() {
        if (closed.get()) {
            return;
        }
        // keep_alive 0 → liberar en cuanto termine la petición
        long delayMs = Math.max(0L, keepAlive.toMillis());
        synchronized (this) {
            cancelPendingUnload();
            pendingUnload = scheduler.schedule(() -> {
                try {
                    unload();
                } catch (RuntimeException ignored) {
                    // best-effort
                }
            }, delayMs, TimeUnit.MILLISECONDS);
        }
    }

    private synchronized void cancelPendingUnload() {
        if (pendingUnload != null) {
            pendingUnload.cancel(false);
            pendingUnload = null;
        }
    }

    private boolean unloadInternalIgnoringClosed() {
        String body = """
                {
                  "model": %s,
                  "keep_alive": 0
                }
                """.formatted(jsonString(model));
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/api/generate"))
                    .timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = httpClient.send(
                    request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
            );
            return response.statusCode() == 200;
        } catch (IOException | InterruptedException exception) {
            if (exception instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return false;
        }
    }

    private String keepAliveJsonValue() {
        long seconds = Math.max(0L, keepAlive.toSeconds());
        return Long.toString(seconds);
    }

    private static Optional<String> extractMessageContent(String json) {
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

    static Duration resolveKeepAlive() {
        return parseKeepAlive(System.getenv("EXPEDIENTES_OLLAMA_KEEP_ALIVE"));
    }

    /**
     * Tiempo que el modelo puede quedarse en RAM tras usarse.
     * Env {@code EXPEDIENTES_OLLAMA_KEEP_ALIVE}: segundos ({@code 0} = liberar al terminar),
     * o duración tipo {@code 90s}, {@code 2m}. Por defecto: 2 minutos.
     */
    static Duration parseKeepAlive(String env) {
        if (env == null || env.isBlank()) {
            return Duration.ofMinutes(2);
        }
        String value = env.trim().toLowerCase();
        try {
            if (value.endsWith("ms")) {
                return Duration.ofMillis(Long.parseLong(value.substring(0, value.length() - 2).trim()));
            }
            if (value.endsWith("s")) {
                return Duration.ofSeconds(Long.parseLong(value.substring(0, value.length() - 1).trim()));
            }
            if (value.endsWith("m")) {
                return Duration.ofMinutes(Long.parseLong(value.substring(0, value.length() - 1).trim()));
            }
            if (value.endsWith("h")) {
                return Duration.ofHours(Long.parseLong(value.substring(0, value.length() - 1).trim()));
            }
            return Duration.ofSeconds(Long.parseLong(value));
        } catch (NumberFormatException ignored) {
            return Duration.ofMinutes(2);
        }
    }
}
