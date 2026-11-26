package shortener.infra;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import shortener.core.Link;
import shortener.core.LinkService;

class PersistenceTest {
    @TempDir Path directory;

    @Test void linkAndVisitsSurviveRestart() throws Exception {
        Path file = directory.resolve("links.tsv");
        Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
        UUID owner = UUID.randomUUID();
        LinkService first = new LinkService(new FileLinkRepository(file), uri -> {}, clock, Duration.ofDays(1), 5);
        Link link = first.create(owner, "https://example.org/путь?q=тест", 3);
        first.open(link.code());
        LinkService restarted = new LinkService(new FileLinkRepository(file), uri -> {}, clock, Duration.ofDays(1), 5);
        Link restored = restarted.list(owner).get(0);
        assertEquals(link.url(), restored.url());
        assertEquals(1, restored.visits());
        restarted.delete(owner, link.code());
        assertTrue(new FileLinkRepository(file).find(link.code()).isEmpty());
    }

    @Test void corruptDataIsReportedInsteadOfSilentlyDiscarded() throws Exception {
        Path file = directory.resolve("broken.tsv");
        Files.writeString(file, "invalid data\n");
        assertThrows(IllegalStateException.class, () -> new FileLinkRepository(file));
    }

    @Test void configurationIsReadFromFile() throws Exception {
        Path file = directory.resolve("config.properties");
        Files.writeString(file, "ttl.seconds=42\ncleanup.interval.seconds=7\ndefault.limit=3\ndata.file=data/links.tsv\n");
        AppConfig config = AppConfig.load(file);
        assertEquals(Duration.ofSeconds(42), config.ttl());
        assertEquals(Duration.ofSeconds(7), config.cleanupInterval());
        assertEquals(3, config.defaultLimit());
        assertEquals(Path.of("data/links.tsv"), config.dataFile());
    }

    @Test void invalidConfigurationIsRejected() throws Exception {
        Path file = directory.resolve("config.properties");
        Files.writeString(file, "ttl.seconds=0\ncleanup.interval.seconds=7\ndefault.limit=3\ndata.file=x\n");
        assertThrows(IllegalArgumentException.class, () -> AppConfig.load(file));
    }
}
