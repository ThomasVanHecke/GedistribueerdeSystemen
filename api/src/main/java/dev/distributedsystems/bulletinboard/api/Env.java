package dev.distributedsystems.bulletinboard.api;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimal environment loader.
 *
 * Values are resolved in this order:
 *   1. a matching JVM system property
 *   2. a matching environment variable
 *   3. the first .env file found while walking up from the working directory
 *   4. the supplied default
 */
public final class Env {
    private static final Map<String, String> FILE_VALUES = load();

    private Env() {}

    public static String get(String key, String def) {
        String property = System.getProperty(key);
        if (property != null && !property.isBlank()) return property.trim();

        String environment = System.getenv(key);
        if (environment != null && !environment.isBlank()) return environment.trim();

        String fileValue = FILE_VALUES.get(key);
        if (fileValue != null && !fileValue.isBlank()) return fileValue;

        return def;
    }

    public static int getInt(String key, int def) {
        return Integer.parseInt(get(key, Integer.toString(def)));
    }

    private static Map<String, String> load() {
        Map<String, String> values = new HashMap<>();
        Path envFile = findEnvFile();
        if (envFile == null) return values;

        try {
            List<String> lines = Files.readAllLines(envFile, StandardCharsets.UTF_8);
            for (String rawLine : lines) {
                String line = rawLine.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;

                int equals = line.indexOf('=');
                if (equals <= 0) continue;

                String key = line.substring(0, equals).trim();
                String value = line.substring(equals + 1).trim();

                if (value.length() >= 2
                        && ((value.startsWith("\"") && value.endsWith("\""))
                                || (value.startsWith("'") && value.endsWith("'")))) {
                    value = value.substring(1, value.length() - 1);
                }

                values.put(key, value);
            }
        } catch (IOException e) {
            System.err.println("warning: cannot read " + envFile + ": " + e.getMessage());
        }

        return values;
    }

    private static Path findEnvFile() {
        String explicit = System.getenv("ENV_FILE");
        if (explicit != null && !explicit.isBlank()) {
            Path explicitPath = Path.of(explicit).toAbsolutePath();
            if (Files.isRegularFile(explicitPath)) return explicitPath;
        }

        Path directory = Path.of(System.getProperty("user.dir", ".")).toAbsolutePath();
        while (directory != null) {
            Path candidate = directory.resolve(".env");
            if (Files.isRegularFile(candidate)) return candidate;
            directory = directory.getParent();
        }

        return null;
    }
}
