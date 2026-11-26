package shortener.infra;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Properties;

/** Application settings loaded from a properties file. */
public record AppConfig(Duration ttl, int defaultLimit, Duration cleanupInterval, Path dataFile) {
    public static AppConfig load(Path path) throws IOException {
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            properties.load(reader);
        }
        long ttlSeconds = positiveLong(properties, "ttl.seconds");
        long intervalSeconds = positiveLong(properties, "cleanup.interval.seconds");
        long limit = positiveLong(properties, "default.limit");
        if (limit > Integer.MAX_VALUE) throw new IllegalArgumentException("default.limit is too large");
        String file = properties.getProperty("data.file", "").trim();
        if (file.isEmpty()) throw new IllegalArgumentException("data.file must not be empty");
        return new AppConfig(Duration.ofSeconds(ttlSeconds), (int) limit,
                Duration.ofSeconds(intervalSeconds), Path.of(file));
    }

    private static long positiveLong(Properties properties, String key) {
        try {
            long value = Long.parseLong(properties.getProperty(key, "").trim());
            if (value <= 0) throw new NumberFormatException();
            return value;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(key + " must be a positive integer", e);
        }
    }
}
