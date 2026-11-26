package shortener.core;

import java.time.Instant;
import java.util.UUID;

/** Immutable persisted link state. */
public record Link(String code, UUID owner, String url, Instant createdAt,
                   Instant expiresAt, int limit, int visits) { }
