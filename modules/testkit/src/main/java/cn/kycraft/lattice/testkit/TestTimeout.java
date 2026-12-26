package cn.kycraft.lattice.testkit;

/** Indicates that a tick or wall-clock test budget expired. */
public final class TestTimeout extends TestFailure {
    /**
     * Creates a timeout with diagnostic text and no structured comparison values.
     *
     * @param message description of the expired budget
     */
    public TestTimeout(String message) {
        super(message);
    }
}
