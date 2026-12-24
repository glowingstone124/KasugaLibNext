package cn.kycraft.lattice.testkit;

/** Represents a structured failure associated with a test and optional step. */
public class TestFailure extends RuntimeException {
    /** Identifier supplied by the execution, or null when unspecified. */
    private final String testId;
    /** Step or assertion identifier, or null when unspecified. */
    private final String stepId;
    /** Expected comparison value, or null when unspecified. */
    private final TestValue expected;
    /** Observed comparison value, or null when unspecified. */
    private final TestValue actual;
    /** Tick recorded at the origin of this failure, or null when unavailable. */
    private final Long tick;

    /**
     * Creates a failure that carries diagnostic text without a test, step, values or tick.
     *
     * @param message text supplied to the exception
     */
    public TestFailure(String message) {
        this(null, null, null, null, null, message);
    }

    /**
     * Creates a structured failure with the supplied execution and observation metadata.
     *
     * @param testId test identifier, or {@code null} when unavailable
     * @param stepId active step or assertion identifier, or {@code null} outside a step
     * @param expected expected strict test value, or {@code null} if unspecified
     * @param actual observed value, or {@code null} if unspecified
     * @param tick recorded tick, or {@code null} when unavailable
     * @param message diagnostic text
     */
    public TestFailure(String testId, String stepId, TestValue expected, TestValue actual, Long tick, String message) {
        super(message);
        this.testId = testId;
        this.stepId = stepId;
        this.expected = expected;
        this.actual = actual;
        this.tick = tick;
    }

    /**
     * Identifies the test associated with the failure.
     *
     * @return the supplied test ID, or {@code null} if unspecified
     */
    public String testId() {
        return testId;
    }

    /**
     * Identifies the associated step or assertion label.
     *
     * @return the supplied identifier, or {@code null} if unspecified
     */
    public String stepId() {
        return stepId;
    }

    /**
     * Exposes the expected value retained by the failure.
     *
     * @return expected test value, or {@code null} when no comparison was supplied
     */
    public TestValue expected() {
        return expected;
    }

    /**
     * Exposes the observed value retained by the failure.
     *
     * @return actual test value, or {@code null} when no comparison was supplied
     */
    public TestValue actual() {
        return actual;
    }

    /**
     * Exposes the tick recorded by the failure's producer.
     *
     * @return recorded tick, or {@code null} when unavailable
     */
    public Long tick() {
        return tick;
    }
}
