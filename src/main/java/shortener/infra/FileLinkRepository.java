package shortener.infra;

import shortener.core.Link;
import shortener.core.LinkRepository;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Persistent repository. Each mutation replaces the data file atomically where supported. */
public final class FileLinkRepository implements LinkRepository {
    private final Path file;
    private final Map<String, Link> links = new LinkedHashMap<>();

    public FileLinkRepository(Path file) {
        this.file = file.toAbsolutePath();
        load();
    }

    private void load() {
        if (!Files.exists(file)) return;
        try {
            int lineNumber = 0;
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                lineNumber++;
                if (line.isBlank()) continue;
                try {
                    String[] parts = line.split("\\t", -1);
                    if (parts.length != 7) throw new IllegalArgumentException("expected seven fields");
                    Link link = new Link(parts[0], UUID.fromString(parts[1]),
                            new String(Base64.getUrlDecoder().decode(parts[2]), StandardCharsets.UTF_8),
                            Instant.parse(parts[3]), Instant.parse(parts[4]),
                            Integer.parseInt(parts[5]), Integer.parseInt(parts[6]));
                    if (links.putIfAbsent(link.code(), link) != null) {
                        throw new IllegalArgumentException("duplicate code");
                    }
                } catch (RuntimeException e) {
                    throw new IllegalStateException("Invalid data in " + file + " at line " + lineNumber, e);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + file, e);
        }
    }

    @Override public synchronized Optional<Link> find(String code) {
        return Optional.ofNullable(links.get(code));
    }

    @Override public synchronized List<Link> findAll() {
        return new ArrayList<>(links.values());
    }

    @Override public synchronized void save(Link link) {
        Map<String, Link> updated = new LinkedHashMap<>(links);
        updated.put(link.code(), link);
        persist(updated);
        links.clear();
        links.putAll(updated);
    }

    @Override public synchronized void delete(String code) {
        if (!links.containsKey(code)) return;
        Map<String, Link> updated = new LinkedHashMap<>(links);
        updated.remove(code);
        persist(updated);
        links.clear();
        links.putAll(updated);
    }

    private void persist(Map<String, Link> values) {
        Path temporary = null;
        try {
            Path parent = file.getParent();
            Files.createDirectories(parent);
            temporary = Files.createTempFile(parent, "links-", ".tmp");
            List<String> lines = new ArrayList<>();
            for (Link link : values.values()) {
                String url = Base64.getUrlEncoder().withoutPadding()
                        .encodeToString(link.url().getBytes(StandardCharsets.UTF_8));
                lines.add(String.join("\t", link.code(), link.owner().toString(), url,
                        link.createdAt().toString(), link.expiresAt().toString(),
                        Integer.toString(link.limit()), Integer.toString(link.visits())));
            }
            Files.write(temporary, lines, StandardCharsets.UTF_8);
            try {
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot save " + file, e);
        } finally {
            if (temporary != null) {
                try { Files.deleteIfExists(temporary); } catch (IOException ignored) { /* best effort */ }
            }
        }
    }
}
