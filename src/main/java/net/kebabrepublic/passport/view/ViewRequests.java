package net.kebabrepublic.passport.view;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pending "may I see your passport" requests. One pending request per owner (the newest wins),
 * expiring after the configured timeout, plus a per-requester cooldown against spam.
 * Requests live only in memory and simply vanish on shutdown.
 */
public final class ViewRequests {

    public record Request(UUID requester, String requesterName, UUID owner, long expiresAt) {
    }

    private final Map<UUID, Request> byOwner = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastRequest = new ConcurrentHashMap<>();

    /** @return remaining cooldown in seconds, or 0 if the request was stored */
    public long create(UUID requester, String requesterName, UUID owner, int timeoutSeconds, int cooldownSeconds) {
        long now = System.currentTimeMillis();
        Long last = lastRequest.get(requester);
        if (last != null && now - last < cooldownSeconds * 1000L) {
            return Math.max(1, (cooldownSeconds * 1000L - (now - last) + 999) / 1000);
        }
        lastRequest.put(requester, now);
        byOwner.put(owner, new Request(requester, requesterName, owner, now + timeoutSeconds * 1000L));
        return 0;
    }

    /** Removes and returns the owner's pending request if it has not expired. */
    public Optional<Request> take(UUID owner) {
        Request r = byOwner.remove(owner);
        if (r == null || r.expiresAt() < System.currentTimeMillis()) {
            return Optional.empty();
        }
        return Optional.of(r);
    }

    /** Takes the request only if it is still the one from this requester (for click buttons). */
    public Optional<Request> take(UUID owner, UUID requester) {
        Request r = byOwner.get(owner);
        if (r == null || !r.requester().equals(requester)) {
            return Optional.empty();
        }
        return take(owner);
    }

    /** Drops requests involving a player who left. */
    public void forget(UUID player) {
        byOwner.remove(player);
        byOwner.values().removeIf(r -> r.requester().equals(player));
    }

    public void purgeExpired() {
        long now = System.currentTimeMillis();
        byOwner.values().removeIf(r -> r.expiresAt() < now);
        lastRequest.values().removeIf(t -> now - t > 3_600_000L);
    }

    public void clear() {
        byOwner.clear();
        lastRequest.clear();
    }
}
