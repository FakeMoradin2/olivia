package com.chong.expedientes.infrastructure.ocr;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * OCR mediante el binario {@code tesseract} del sistema (CLI).
 * Si no está instalado, el motor queda deshabilitado sin tumbar la app.
 */
public class TesseractCliOcrEngine implements OcrEngine {

    private final String tesseractCommand;
    private final String languages;
    private final Boolean availableOverride;

    public TesseractCliOcrEngine() {
        this("tesseract", "spa+eng", null);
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
        try {
            Process process = new ProcessBuilder(tesseractCommand, "--version")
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

    @Override
    public String recognize(BufferedImage image) {
        if (image == null) {
            return "";
        }

        Path tempImage = null;
        try {
            tempImage = Files.createTempFile("expedientes-ocr-", ".png");
            ImageIO.write(image, "png", tempImage.toFile());

            Process process = new ProcessBuilder(
                    tesseractCommand,
                    tempImage.toAbsolutePath().toString(),
                    "stdout",
                    "-l", languages,
                    "--psm", "6"
            ).redirectErrorStream(true).start();

            String output;
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8)
            )) {
                output = reader.lines().collect(Collectors.joining("\n"));
            }

            boolean finished = process.waitFor(60, TimeUnit.SECONDS);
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
                : "OCR no disponible (instala Tesseract para PDFs escaneados)";
    }
}
