package cn.kycraft.lattice.core.ui;

import java.util.LinkedHashSet;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Identity of one open view. The device owns the operation order and state revision.
 * Requests use opaque retry keys, never client-assigned operation numbers. Game thread only.
 */
public final class SharedAttachment {
    private final UUID id = UUID.randomUUID();
    private final RecentRequests recent = new RecentRequests();

    /** Routing token for this opening. The server still checks the actor and device. */
    public UUID id() { return id; }

    /** Create one retry key per gesture. A retransmission reuses its original key. */
    public static long requestKey() {
        long key;
        do key = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
        while ((int) key == 0);
        return key;
    }

    /** Accept one input from the actual attached viewer, ignoring recent duplicate deliveries. */
    public boolean consume(UUID token, long key) { return id.equals(token) && recent.add(key); }

    /** Bounded duplicate filter for an ordered game connection or a shared command queue. */
    public static final class RecentRequests {
        private final LinkedHashSet<Long> seen = new LinkedHashSet<>();

        /** Returns false for invalid or recently delivered keys. Magnitude never determines ordering. */
        public boolean add(long key) {
            if (key <= 0 || !seen.add(key)) return false;
            if (seen.size() > 256) seen.removeFirst();
            return true;
        }
    }
}
