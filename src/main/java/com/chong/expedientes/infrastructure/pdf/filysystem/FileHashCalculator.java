package com.chong.expedientes.infrastructure.pdf.filysystem;

import com.chong.expedientes.exception.PdfAnalysisException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

public class FileHashCalculator {

    public String calculateSha256(Path path) {
        try {
            // Crea el algoritmo SHA-256.
            MessageDigest digest = MessageDigest.getInstance("SHA-256");

            // Abre el archivo y lo cierra automáticamente.
            try (InputStream inputStream = Files.newInputStream(path)) {

                // Lee el archivo en bloques de 8 KB.
                byte[] buffer = new byte[8192];
                int bytesRead;

                // Envía cada bloque al cálculo del hash.
                while ((bytesRead = inputStream.read(buffer)) != -1) {
                    digest.update(buffer, 0, bytesRead);
                }
            }

            // Obtiene el hash como arreglo de bytes.
            byte[] hashBytes = digest.digest();

            // Convierte los bytes a texto hexadecimal.
            StringBuilder hexadecimal =
                    new StringBuilder(hashBytes.length * 2);

            for (byte hashByte : hashBytes) {
                hexadecimal.append(
                        String.format("%02x", hashByte & 0xff)
                );
            }

            return hexadecimal.toString();

        } catch (IOException | NoSuchAlgorithmException exception) {
            throw new PdfAnalysisException(
                    "No fue posible calcular el hash del archivo: " + path,
                    exception
            );
        }
    }
}