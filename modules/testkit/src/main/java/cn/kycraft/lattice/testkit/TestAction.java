package cn.kycraft.lattice.testkit;

/**
 * Synchronous body of a {@link LatticeTestCase#step(String, int, TestAction) test step}.
 * Use a game-thread bridge when the work must run on the client or server tick thread.
 *
 * @param <T> type returned to the calling test
 */
@FunctionalInterface
public interface TestAction<T> {
    /**
     * Performs the work for this step. The caller records its result or failure and
     * enforces the enclosing deadline.
     *
     * @return the action result, which may be {@code null}
     * @throws Exception if the operation fails
     */
    T run() throws Exception;
}
