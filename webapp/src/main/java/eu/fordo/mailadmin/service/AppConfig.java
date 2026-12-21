package eu.fordo.mailadmin.service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * Single source of truth for /etc/mailadmin/config.properties — DB and RabbitMQ
 * settings all live in this one file. DB settings are edited directly on the host only
 * (the app can't rewrite its own DB credentials before it can even connect). RabbitMQ
 * settings can also be updated from the admin UI via update(), which rewrites just the
 * matching lines in place — preserving comments and untouched keys — rather than using
 * Properties.store(), which would silently drop the file's comments.
 */
public final class AppConfig {

    private static final Path CONFIG_PATH = Path.of("/etc/mailadmin/config.properties");
    private static final List<String> MANDATORY_KEYS = List.of("db.url", "db.user", "db.password");

    /** What is wrong with the config file; detail is the unreadable cause or the missing keys. */
    public record Problem(Kind kind, String detail) {
        public enum Kind { NOT_FOUND, UNREADABLE, MISSING_VALUES }
    }

    private static volatile String loadError;
    private static volatile Properties props = load();

    private AppConfig() {}

    private static Properties load() {
        Properties p = new Properties();
        loadError = null;
        if (Files.isReadable(CONFIG_PATH)) {
            try (InputStream in = Files.newInputStream(CONFIG_PATH)) {
                p.load(in);
            } catch (IOException | IllegalArgumentException e) {
                loadError = e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage());
                return new Properties();
            }
        }
        return p;
    }

    public static synchronized void reload() {
        props = load();
    }

    public static String get(String key, String defaultValue) {
        return props.getProperty(key, defaultValue);
    }

    public static int getInt(String key, int defaultValue) {
        String v = props.getProperty(key);
        return v == null || v.isBlank() ? defaultValue : Integer.parseInt(v.trim());
    }

    public static boolean getBoolean(String key, boolean defaultValue) {
        String v = props.getProperty(key);
        return v == null || v.isBlank() ? defaultValue : "true".equalsIgnoreCase(v.trim());
    }

    /** Public URL the app is served at behind a reverse proxy (e.g. https://dovecot.fordo.eu); empty when unset. */
    public static String baseUrl() {
        return get("app.base-url", "").trim().replaceAll("/+$", "");
    }

    /** The first thing wrong with the config file, or null when it is present, readable and complete. */
    public static Problem problem() {
        if (!Files.exists(CONFIG_PATH)) {
            return new Problem(Problem.Kind.NOT_FOUND, "");
        }
        if (!Files.isReadable(CONFIG_PATH)) {
            return new Problem(Problem.Kind.UNREADABLE, "");
        }
        if (loadError != null) {
            return new Problem(Problem.Kind.UNREADABLE, loadError);
        }
        List<String> missing = missingMandatoryKeys();
        return missing.isEmpty() ? null : new Problem(Problem.Kind.MISSING_VALUES, String.join(", ", missing));
    }

    private static List<String> missingMandatoryKeys() {
        return MANDATORY_KEYS.stream().filter(k -> get(k, "").isBlank()).toList();
    }

    /** Drives the setup-wizard gate: true only once real DB credentials have been written. */
    public static boolean hasDbCredentials() {
        return missingMandatoryKeys().isEmpty();
    }

    public static String configFilePath() {
        return CONFIG_PATH.toString();
    }

    /**
     * Rewrites only the given keys, line by line, leaving comments, blank lines, and every
     * other key untouched. Keys not already present in the file are appended at the end.
     * Writes to a temp file in the same directory and renames atomically.
     */
    public static synchronized void update(Map<String, String> updates) throws IOException {
        List<String> existingLines;
        if (Files.isReadable(CONFIG_PATH)) {
            existingLines = Files.readAllLines(CONFIG_PATH, StandardCharsets.UTF_8);
        } else {
            // The file vanished out from under a running app (e.g. deleted by mistake) — fall
            // back to reconstructing from the in-memory cache (whatever was last successfully
            // loaded) instead of treating it as empty. Otherwise the very first save after
            // that would silently drop every other previously-known key (db.*, rabbitmq.*,
            // ...), not just overwrite the ones actually being updated.
            existingLines = new ArrayList<>();
            for (String key : props.stringPropertyNames()) {
                existingLines.add(key + "=" + props.getProperty(key));
            }
        }

        Map<String, String> remaining = new LinkedHashMap<>(updates);
        List<String> newLines = new ArrayList<>();
        for (String line : existingLines) {
            String trimmed = line.trim();
            boolean replaced = false;
            if (!trimmed.isEmpty() && !trimmed.startsWith("#")) {
                int eq = trimmed.indexOf('=');
                if (eq > 0) {
                    String key = trimmed.substring(0, eq).trim();
                    if (remaining.containsKey(key)) {
                        newLines.add(key + "=" + remaining.remove(key));
                        replaced = true;
                    }
                }
            }
            if (!replaced) {
                newLines.add(line);
            }
        }
        for (Map.Entry<String, String> leftover : remaining.entrySet()) {
            newLines.add(leftover.getKey() + "=" + leftover.getValue());
        }

        if (CONFIG_PATH.getParent() != null && !Files.isDirectory(CONFIG_PATH.getParent())) {
            Files.createDirectories(CONFIG_PATH.getParent()); // best-effort; setup wizard instructs creating this ahead of time too
        }
        Path tmp = CONFIG_PATH.resolveSibling(CONFIG_PATH.getFileName() + ".tmp");
        Files.write(tmp, newLines, StandardCharsets.UTF_8);
        Files.move(tmp, CONFIG_PATH, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        reload();
    }
}
