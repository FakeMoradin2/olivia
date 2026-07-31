package com.chong.expedientes.infrastructure.ocr;

import java.awt.image.BufferedImage;

/**
 * Motor OCR opcional. Si no está disponible, {@link #isAvailable()} es false.
 */
public interface OcrEngine {

    boolean isAvailable();

    String recognize(BufferedImage image);
}
