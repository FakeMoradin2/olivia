package com.chong.expedientes.infrastructure.ocr;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * OCR mediante el binario {@code tesseract} del sistema (CLI).
 * Busca rutas comunes de Homebrew y PATH. Si no está, queda deshabilitado.
 */
public class TesseractCliOcrEngine implements OcrEngine {

    private final String tesseractCommand;
    private final String languages;
    private final Boolean availableOverride;
    private Boolean cachedAvailability;

    public TesseractCliOcrEngine() {
        this(resolveCommand(), resolveLanguages(), null);
    }

    TesseractCliOcrEngine(String tesseractCommand, String languages, Boolean availableOverride) {
        this.tesseractCommand = tesseractCommand;
        this.languages = languages;
        this.availableOverride = availableOverride;
    }

    @Override
    public boolean isAvailable() {
        if (availableOverride != null) {
            return availableOverride;
        }
        if (cachedAvailability != null) {
            return cachedAvailability;
        }
        cachedAvailability = probe(tesseractCommand);
        return cachedAvailability;
    }

    @Override
    public String recognize(BufferedImage image) {
        if (image == null || !isAvailable()) {
            return "";
        }

        BufferedImage prepared = ImagePreprocessor.prepare(image);
        Path tempImage = null;
        try {
            tempImage = Files.createTempFile("expedientes-ocr-", ".png");
            ImageIO.write(prepared, "png", tempImage.toFile());

            String text = runTesseract(tempImage, languages, "6");
            if (text.isBlank()) {
                text = runTesseract(tempImage, languages, "4");
            }
            if (text.isBlank() && languages.contains("+")) {
                text = runTesseract(tempImage, "spa", "6");
            }
            if (text.isBlank()) {
                text = runTesseract(tempImage, "eng", "6");
            }
            return text;
        } catch (IOException exception) {
            return "";
        } finally {
            if (tempImage != null) {
                try {
                    Files.deleteIfExists(tempImage);
                } catch (IOException ignored) {
                    // best effort
                }
            }
        }
    }

    public String availabilityMessage() {
        return isAvailable()
                ? "OCR activo (" + languages.toUpperCase(Locale.ROOT) + ")"
                : "OCR no disponible (brew install tesseract tesseract-lang)";
    }

    public String commandPath() {
        return tesseractCommand;
    }

    private String runTesseract(Path image, String langs, String psm) {
        try {
            Process process = new ProcessBuilder(
                    tesseractCommand,
                    image.toAbsolutePath().toString(),
                    "stdout",
                    "-l", langs,
                    "--psm", psm,
                    "-c", "preserve_interword_spaces=1"
            ).redirectErrorStream(true).start();

            String output;
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8)
            )) {
                output = reader.lines().collect(Collectors.joining("\n"));
            }

            boolean finished = process.waitFor(90, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return "";
            }
            if (process.exitValue() != 0) {
                return "";
            }
            return output == null ? "" : output.trim();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return "";
        } catch (IOException exception) {
            return "";
        }
    }

    private static boolean probe(String command) {
        try {
            Process process = new ProcessBuilder(command, "--version")
                    .redirectErrorStream(true)
                    .start();
            boolean finished = process.waitFor(4, TimeUnit.SECONDS);
            return finished && process.exitValue() == 0;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return false;
        } catch (IOException exception) {
            return false;
        }
    }

    private static String resolveCommand() {
        List<String> candidates = List.of(
                "tesseract",
                "/opt/homebrew/bin/tesseract",
                "/usr/local/bin/tesseract",
                "/usr/bin/tesseract"
        );
        for (String candidate : candidates) {
            if (probe(candidate)) {
                return candidate;
            }
        }
        return "tesseract";
    }

    private static String resolveLanguages() {
        // Preferir español+inglés; si no hay spa instalado, Tesseract fallará y se reintenta eng.
        return "spa+eng";
    }
}
