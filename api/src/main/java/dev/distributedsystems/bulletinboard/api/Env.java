package dev.distributedsystems.bulletinboard.api;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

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
    private static final SecureRandom random = new SecureRandom();
    private static final KeyGenerator key;
    private static final EncryptionCodec<Message> codec;

    static {
        try {
            key = generateKey();
            codec = generateCodec();
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException(e);
        }
    }

    private Env() {}

    private static KeyGenerator generateKey() throws NoSuchAlgorithmException {
        return KeyGenerator.getInstance("AES");
    }

    private static EncryptionCodec<Message> generateCodec() {
        SecretKey aesKey = resolveChatKey();
        return Message.getCodec(aesKey, random);
    }

    /**
     * CHAT_KEY is a shared AES-256 key encoded as 64 hex characters. When it
     * is set (same value in every client), all clients can decrypt each
     * other's messages. When it is missing, a random key is generated for this
     * process and printed so it can be copied to the other clients.
     */
    private static SecretKey resolveChatKey() {
        String configured = get("CHAT_KEY", "");
        if (!configured.isBlank()) {
            try {
                byte[] bytes = HexFormat.of().parseHex(configured);
                return new SecretKeySpec(bytes, "AES");
            } catch (IllegalArgumentException e) {
                System.err.println("[env] invalid CHAT_KEY (expected 64 hex chars), generating a random key");
            }
        }

        key.init(256);
        SecretKey generated = key.generateKey();
        System.out.println("[env] no shared key configured; generated CHAT_KEY="
                + HexFormat.of().formatHex(generated.getEncoded())
                + " (set CHAT_KEY to this value in every client to chat)");
        return generated;
    }

    public static EncryptionCodec<Message> getCodec() {
        return codec;
    }

    public static KeyGenerator getKey() {
        return key;
    }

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
