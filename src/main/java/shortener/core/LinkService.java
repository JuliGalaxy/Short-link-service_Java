package shortener.core;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Business rules for creating, using and managing links. */
public final class LinkService {
    private static final String ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
    private final LinkRepository repository;
    private final Browser browser;
    private final Clock clock;
    private final Duration ttl;
    private final int defaultLimit;
    private final SecureRandom random = new SecureRandom();

    public LinkService(LinkRepository repository, Browser browser, Clock clock, Duration ttl, int defaultLimit) {
        this.repository = Objects.requireNonNull(repository);
        this.browser = Objects.requireNonNull(browser);
        this.clock = Objects.requireNonNull(clock);
        this.ttl = Objects.requireNonNull(ttl);
        if (ttl.isZero() || ttl.isNegative() || defaultLimit < 1) {
            throw new IllegalArgumentException("TTL и лимит должны быть положительными");
        }
        this.defaultLimit = defaultLimit;
    }

    public int defaultLimit() { return defaultLimit; }

    public synchronized Link create(UUID owner, String url, int limit) {
        Objects.requireNonNull(owner, "owner");
        validateUrl(url);
        validateLimit(limit);
        String code;
        do {
            StringBuilder result = new StringBuilder();
            for (int i = 0; i < 8; i++) result.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
            code = result.toString();
        } while (repository.find(code).isPresent());
        Instant now = clock.instant();
        Link link = new Link(code, owner, url, now, now.plus(ttl), limit, 0);
        repository.save(link);
        return link;
    }

    /** Opens the destination and counts only successful browser launches. */
    public synchronized Link open(String code) throws IOException {
        Link link = requireActive(code);
        if (link.visits() >= link.limit()) throw new LinkException("Лимит переходов исчерпан. Создайте новую ссылку.");
        browser.open(URI.create(link.url()));
        Link updated = new Link(link.code(), link.owner(), link.url(), link.createdAt(), link.expiresAt(), link.limit(), link.visits() + 1);
        repository.save(updated);
        return updated;
    }

    public synchronized Link editLimit(UUID owner, String code, int limit) {
        validateLimit(limit);
        Link link = requireOwned(owner, code);
        if (limit < link.visits()) throw new LinkException("Лимит не может быть меньше числа переходов");
        Link updated = new Link(link.code(), link.owner(), link.url(), link.createdAt(), link.expiresAt(), limit, link.visits());
        repository.save(updated);
        return updated;
    }

    public synchronized void delete(UUID owner, String code) {
        requireOwned(owner, code);
        repository.delete(code);
    }

    public synchronized List<Link> list(UUID owner) {
        Objects.requireNonNull(owner, "owner");
        return repository.findAll().stream().filter(link -> link.owner().equals(owner))
                .filter(link -> clock.instant().isBefore(link.expiresAt())).toList();
    }

    /** Deletes expired links, returning them so the caller can notify users. */
    public synchronized List<Link> cleanup() {
        Instant now = clock.instant();
        List<Link> expired = new ArrayList<>();
        for (Link link : repository.findAll()) {
            if (!now.isBefore(link.expiresAt())) {
                repository.delete(link.code());
                expired.add(link);
            }
        }
        return expired;
    }

    private Link requireActive(String code) {
        Link link = repository.find(code).orElseThrow(() -> new LinkException("Ссылка не найдена или срок её действия истёк. Создайте новую ссылку."));
        if (!clock.instant().isBefore(link.expiresAt())) {
            repository.delete(code);
            throw new LinkException("Срок действия ссылки истёк. Создайте новую ссылку.");
        }
        return link;
    }

    private Link requireOwned(UUID owner, String code) {
        Link link = requireActive(code);
        if (!link.owner().equals(owner)) throw new LinkException("Управлять ссылкой может только её владелец");
        return link;
    }

    private static void validateLimit(int limit) {
        if (limit < 1) throw new LinkException("Лимит переходов должен быть положительным целым числом");
    }

    private static void validateUrl(String url) {
        try {
            URI uri = new URI(Objects.requireNonNull(url));
            if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null || uri.getUserInfo() != null) {
                throw new LinkException("Введите корректный HTTP или HTTPS URL");
            }
        } catch (URISyntaxException | NullPointerException e) {
            throw new LinkException("Введите корректный HTTP или HTTPS URL");
        }
    }
}
