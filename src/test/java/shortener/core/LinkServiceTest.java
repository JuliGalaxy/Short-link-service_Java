package shortener.core;

import static org.junit.jupiter.api.Assertions.*;
import java.io.IOException;
import java.net.URI;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class LinkServiceTest {
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private final UUID owner = UUID.randomUUID();
    private final UUID other = UUID.randomUUID();
    private MemoryRepository repository;
    private List<URI> opened;
    private LinkService service;

    @BeforeEach void setup() {
        repository = new MemoryRepository();
        opened = new ArrayList<>();
        service = at(NOW, opened::add);
    }
    private LinkService at(Instant instant, Browser browser) {
        return new LinkService(repository, browser, Clock.fixed(instant, ZoneOffset.UTC), Duration.ofHours(1), 5);
    }
    @Test void createsAndStoresLink() {
        Link link = service.create(owner, "https://example.org/a", 3);
        assertEquals(owner, link.owner());
        assertEquals("https://example.org/a", link.url());
        assertEquals(0, link.visits());
        assertEquals(link, repository.find(link.code()).orElseThrow());
    }
    @Test void sameUrlForDifferentUsersHasDifferentCodes() {
        Link first = service.create(owner, "https://example.org", 1);
        Link second = service.create(other, "https://example.org", 1);
        assertNotEquals(first.code(), second.code());
    }
    @Test void sameUserCanCreateSeveralLinks() {
        service.create(owner, "https://example.org/a", 1);
        service.create(owner, "https://example.org/b", 1);
        assertEquals(2, service.list(owner).size());
    }
    @Test void listIsIsolatedByOwner() {
        Link mine = service.create(owner, "https://example.org/a", 1);
        service.create(other, "https://example.org/b", 1);
        assertEquals(List.of(mine), service.list(owner));
    }
    @Test void lifetimeComesFromConfiguration() {
        Link link = service.create(owner, "https://example.org", 1);
        assertEquals(NOW.plus(Duration.ofHours(1)), link.expiresAt());
        assertEquals(5, service.defaultLimit());
    }
    @Test void opensOriginalUrlAndCountsVisit() throws IOException {
        Link link = service.create(owner, "https://example.org/path?q=1", 2);
        assertEquals(1, service.open(link.code()).visits());
        assertEquals(List.of(URI.create(link.url())), opened);
        assertEquals(1, repository.find(link.code()).orElseThrow().visits());
    }
    @Test void blocksAfterExactlyTheLimit() throws IOException {
        Link link = service.create(owner, "https://example.org", 2);
        service.open(link.code());
        service.open(link.code());
        assertThrows(LinkException.class, () -> service.open(link.code()));
        assertEquals(2, opened.size());
    }
    @Test void browserFailureDoesNotCountVisit() {
        Link link = service.create(owner, "https://example.org", 1);
        LinkService failing = at(NOW, uri -> { throw new IOException("browser unavailable"); });
        assertThrows(IOException.class, () -> failing.open(link.code()));
        assertEquals(0, repository.find(link.code()).orElseThrow().visits());
    }
    @Test void rejectsUnknownCode() {
        assertThrows(LinkException.class, () -> service.open("unknown"));
    }
    @Test void ownerCanChangeLimit() {
        Link link = service.create(owner, "https://example.org", 1);
        assertEquals(4, service.editLimit(owner, link.code(), 4).limit());
        assertEquals(4, repository.find(link.code()).orElseThrow().limit());
    }
    @Test void otherUserCannotChangeLimit() {
        Link link = service.create(owner, "https://example.org", 1);
        assertThrows(LinkException.class, () -> service.editLimit(other, link.code(), 4));
        assertEquals(1, repository.find(link.code()).orElseThrow().limit());
    }
    @Test void limitCannotBeLowerThanVisits() throws IOException {
        Link link = service.create(owner, "https://example.org", 3);
        service.open(link.code());
        service.open(link.code());
        assertThrows(LinkException.class, () -> service.editLimit(owner, link.code(), 1));
    }
    @Test void ownerCanDeleteLink() {
        Link link = service.create(owner, "https://example.org", 1);
        service.delete(owner, link.code());
        assertTrue(repository.find(link.code()).isEmpty());
    }
    @Test void otherUserCannotDeleteLink() {
        Link link = service.create(owner, "https://example.org", 1);
        assertThrows(LinkException.class, () -> service.delete(other, link.code()));
        assertTrue(repository.find(link.code()).isPresent());
    }
    @Test void expiredLinkIsBlockedAndRemovedAtBoundary() {
        Link link = service.create(owner, "https://example.org", 1);
        assertThrows(LinkException.class, () -> at(link.expiresAt(), opened::add).open(link.code()));
        assertTrue(repository.find(link.code()).isEmpty());
    }
    @Test void cleanupRemovesOnlyExpiredLinksAndReturnsThem() {
        Link expired = service.create(owner, "https://example.org/old", 1);
        Link active = at(NOW.plusSeconds(1800), opened::add).create(owner, "https://example.org/new", 1);
        assertEquals(List.of(expired), at(NOW.plusSeconds(3600), opened::add).cleanup());
        assertEquals(List.of(active), repository.findAll());
    }
    @Test void expiredLinksAreNotListed() {
        service.create(owner, "https://example.org", 1);
        assertTrue(at(NOW.plusSeconds(3600), opened::add).list(owner).isEmpty());
    }
    @Test void rejectsNonHttpUrlsAndMalformedHosts() {
        for (String url : List.of("file:///etc/passwd", "javascript:alert(1)", "https://", "https://user@example.org", "not a url")) {
            assertThrows(LinkException.class, () -> service.create(owner, url, 1), url);
        }
    }
    @Test void rejectsNonPositiveLimits() {
        assertThrows(LinkException.class, () -> service.create(owner, "https://example.org", 0));
        Link link = service.create(owner, "https://example.org", 1);
        assertThrows(LinkException.class, () -> service.editLimit(owner, link.code(), -1));
    }
    @Test void rejectsInvalidConfiguration() {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        assertThrows(IllegalArgumentException.class, () -> new LinkService(repository, opened::add, clock, Duration.ZERO, 1));
        assertThrows(IllegalArgumentException.class, () -> new LinkService(repository, opened::add, clock, Duration.ofHours(1), 0));
    }
    private static final class MemoryRepository implements LinkRepository {
        private final Map<String, Link> links = new LinkedHashMap<>();
        public Optional<Link> find(String code) { return Optional.ofNullable(links.get(code)); }
        public List<Link> findAll() { return new ArrayList<>(links.values()); }
        public void save(Link link) { links.put(link.code(), link); }
        public void delete(String code) { links.remove(code); }
    }
}
