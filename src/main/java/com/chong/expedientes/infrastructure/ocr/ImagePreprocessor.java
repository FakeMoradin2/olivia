package com.chong.expedientes.infrastructure.ocr;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.color.ColorSpace;
import java.awt.image.BufferedImage;
import java.awt.image.ColorConvertOp;
import java.awt.image.RescaleOp;

/**
 * Preprocesado ligero para mejorar OCR en escaneos oscuros o de bajo contraste.
 */
public final class ImagePreprocessor {

    private ImagePreprocessor() {
    }

    public static BufferedImage prepare(BufferedImage source) {
        if (source == null) {
            return null;
        }

        BufferedImage gray = new BufferedImage(
                source.getWidth(),
                source.getHeight(),
                BufferedImage.TYPE_BYTE_GRAY
        );
        new ColorConvertOp(ColorSpace.getInstance(ColorSpace.CS_GRAY), null)
                .filter(source, gray);

        BufferedImage contrasted = new BufferedImage(
                gray.getWidth(),
                gray.getHeight(),
                BufferedImage.TYPE_BYTE_GRAY
        );
        new RescaleOp(1.25f, 15f, null).filter(gray, contrasted);

        // Upscale suave si la página es pequeña (escaneos a baja resolución).
        if (contrasted.getWidth() < 1200) {
            int targetWidth = contrasted.getWidth() * 2;
            int targetHeight = contrasted.getHeight() * 2;
            BufferedImage scaled = new BufferedImage(targetWidth, targetHeight, BufferedImage.TYPE_BYTE_GRAY);
            Graphics2D g = scaled.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(contrasted, 0, 0, targetWidth, targetHeight, null);
            g.dispose();
            return scaled;
        }

        return contrasted;
    }
}
