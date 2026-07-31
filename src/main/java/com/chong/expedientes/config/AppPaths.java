package com.chong.expedientes.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Rutas locales de datos de Oliv.ia (nunca en la nube).
 */
public final class AppPaths {

    private AppPaths() {
    }

    public static Path dataDirectory() {
        String override = System.getenv("OLIVIA_DATA_DIR");
        if (override != null && !override.isBlank()) {
            return Path.of(override.trim());
        }

        String os = System.getProperty("os.name", "").toLowerCase();
        Path home = Path.of(System.getProperty("user.home"));
        if (os.contains("mac")) {
            return home.resolve("Library").resolve("Application Support").resolve("Oliv.ia");
        }
        if (os.contains("win")) {
            String appData = System.getenv("APPDATA");
            if (appData != null && !appData.isBlank()) {
                return Path.of(appData).resolve("Oliv.ia");
            }
            return home.resolve("AppData").resolve("Roaming").resolve("Oliv.ia");
        }
        return home.resolve(".olivia");
    }

    public static Path databaseFile() {
        return dataDirectory().resolve("library.db");
    }

    public static Path ensureDataDirectory() throws IOException {
        Path dir = dataDirectory();
        Files.createDirectories(dir);
        return dir;
    }
}
