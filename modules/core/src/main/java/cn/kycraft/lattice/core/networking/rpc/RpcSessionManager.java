package cn.kycraft.lattice.core.networking.rpc;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.PriorityQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Tracks outstanding requests for one RPC endpoint. Each assigned session is indexed by id for
 * replies and by wall-clock deadline for an explicit {@link #checkTimeout()} sweep. A matching reply
 * can settle a session after its deadline if the sweep has not removed it yet. Replies and sweeps
 * remove the entry under the bookkeeping lock and complete its future outside that lock. Completing
 * or cancelling the returned future directly changes its outcome; the entry remains indexed until
 * a matching reply or timeout sweep removes it.
 * @param <T> response value delivered by this endpoint
 */
public class RpcSessionManager<T> {
    /**
     * Counter used by {@link #nextSessionId()} to allocate ids within this manager; initially zero.
     */
    protected AtomicLong sessionIdCounter = new AtomicLong(0);

    /**
     * The correlation id, completion handle, deadline and expected responder for one request. The
     * manager marks success, rejection or timeout on the same future it returned at assignment.
     * @param <T> response value type
     * @param id correlation id written to request and reply envelopes
     * @param future completion handle shared with the requester
     * @param timeoutAt absolute deadline in milliseconds on the {@link System#currentTimeMillis()} clock
     * @param accepts expected responder matched using its {@code equals} method, or null to accept any
     *     responder
     */
    public record Session<T>(Long id, CompletableFuture<T> future, long timeoutAt, Object accepts) implements Comparable<Session<T>> {
        /**
         * Orders sessions by their absolute deadline alone. Distinct ids can compare equal if they expire
         * at the same millisecond.
         * @param o session to compare
         * @return negative, zero or positive when this deadline is earlier, equal or later
         * @throws NullPointerException if the other session is null
         */
        @Override
        public int compareTo(@NotNull RpcSessionManager.Session<T> o) {
            return Long.compare(this.timeoutAt, o.timeoutAt);
        }

        /**
         * Wraps a request or reply value with this session's id using the supplied packet type.
         * @param <S> payload value type, independent of the session's response type
         * @param wrapper envelope factory for the packet's channel
         * @param value value to carry
         * @return a new packet sharing this correlation id
         */
        public <S> IdentifiedRpcPacketType<S>.Packet wrap(IdentifiedRpcPacketType<S> wrapper,S value) {
            return wrapper.wrap(id, value);
        }
    }

    /**
     * Monitor for updates to both the deadline queue and id index. The manager removes entries
     * under this monitor and invokes future completion after releasing it.
     */
    protected final Object lock = new Object();

    /**
     * Pending sessions ordered by deadline; equal deadlines compare equally. Access together
     * with the id index under {@link #lock}.
     */
    protected PriorityQueue<Session<T>> sessions = new PriorityQueue<>(16);
    /**
     * Outstanding sessions keyed by correlation id. Entries are removed together with the deadline
     * queue under {@link #lock} before an accepted reply or timeout completes its future.
     */
    protected HashMap<Long, Session<T>> sessionMap = new HashMap<>(16);

    /**
     * Increments this manager's counter and returns the new correlation id. The default counter
     * starts at zero, so the first allocation returns one.
     * @return the next id in this manager's sequence
     */
    protected long nextSessionId() {
        return sessionIdCounter.incrementAndGet();
    }

    /**
     * Creates an incomplete future, allocates a correlation id and registers the session in both
     * indexes. The deadline is the current wall-clock time plus the supplied milliseconds, saturating at
     * {@link Long#MAX_VALUE} on positive overflow. Completion is driven by replies or a later timeout
     * sweep; assigning a nonpositive timeout does not itself settle the future.
     * @param timeout time in milliseconds relative to assignment
     * @param accepts expected responder for subsequent replies, or null to match any responder
     * @return the newly registered session
     */
    public Session<T> assign(long timeout, Object accepts) {
        Session<T> session;
        synchronized (lock) {
            long id = nextSessionId();
            // saturatedAdd: a huge timeout (e.g. Long.MAX_VALUE - 1) must not overflow the deadline
            // into the past, which would make every session time out on the first checkTimeout().
            session = new Session<>(id, new CompletableFuture<>(), saturatedAdd(System.currentTimeMillis(), timeout), accepts);
            sessions.add(session);
            sessionMap.put(id, session);
        }
        return session;
    }

    /**
     * Takes one wall-clock reading, removes all outstanding sessions whose deadlines are at or before
     * it, then attempts exceptional completion with {@link RpcTimeoutException} outside the lock on the
     * calling thread. Call periodically to drive expiry. Equal deadlines have no defined relative order.
     * @return a newly allocated list of removed sessions in nondecreasing deadline order
     */
    public List<Session<T>> checkTimeout() {
        long now = System.currentTimeMillis();
        List<Session<T>> expired = new ArrayList<>();
        synchronized (lock) {
            Session<T> session;
            while ((session = sessions.peek()) != null && session.timeoutAt <= now) {
                sessions.poll();
                sessionMap.remove(session.id);
                expired.add(session);
            }
        }
        for (Session<T> session : expired) {
            session.future.completeExceptionally(new RpcTimeoutException("RPC Session " + session.id + " timed out."));
        }
        return expired;
    }

    /**
     * Removes a pending session whose responder matches, then completes its future with the reply on
     * the calling thread. Unknown ids, duplicate replies and mismatched responders leave the manager
     * unchanged. A response can carry a null result.
     * @param id correlation id of the request
     * @param result value to deliver to the requester
     * @param player responder compared to the session's expected responder
     */
    public void accept(Long id, T result, Object player) {
        Session<T> session = take(id, player);
        if (session != null) {
            session.future.complete(result);
        }
    }

    /**
     * Removes a pending session whose responder matches, then completes its future exceptionally
     * with the supplied failure on the calling thread. Unknown ids, duplicate replies and mismatched
     * responders leave the manager unchanged.
     * @param id correlation id of the request
     * @param e non-null failure to deliver to the requester
     * @param player responder compared to the session's expected responder
     * @throws NullPointerException if a matching session is removed and the supplied failure is null
     */
    public void reject(Long id, Exception e, Object player) {
        Session<T> session = take(id, player);
        if (session != null) {
            session.future.completeExceptionally(e);
        }
    }

    /**
     * Lock-protected bookkeeping for accept/reject: player matching + cleanup from both structures.
     * Returns the session whose future must be completed by the caller (outside the lock), or null
     * when the session is unknown or the player is not the expected acceptor.
     */
    private Session<T> take(Long id, Object player) {
        synchronized (lock) {
            Session<T> session = sessionMap.get(id);
            if (session == null || (session.accepts() != null && !session.accepts.equals(player))) {
                return null;
            }
            sessions.remove(session);
            sessionMap.remove(id);
            return session;
        }
    }

    /** {@code base + delta} saturated at {@link Long#MAX_VALUE} — addition overflow must never turn
     * a timeout deadline negative (the "double-kill" bug where the first tick() dropped every session). */
    static long saturatedAdd(long base, long delta) {
        try {
            return Math.addExact(base, delta);
        } catch (ArithmeticException overflow) {
            return Long.MAX_VALUE;
        }
    }
}
