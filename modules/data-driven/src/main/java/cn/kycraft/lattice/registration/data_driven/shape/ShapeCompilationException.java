package cn.kycraft.lattice.registration.data_driven.shape;

import java.util.List;

/** Aggregated failures raised by the legacy builder adapter. */
public final class ShapeCompilationException extends IllegalArgumentException {
    /** Immutable individual failure messages. */
    private final List<String> failures;

    /**
     * Creates an exception containing all legacy compilation failures.
     *
     * @param failures failure messages
     */
    public ShapeCompilationException(List<String> failures) {
        super(String.join(System.lineSeparator(), failures));
        this.failures = List.copyOf(failures);
    }

    /**
     * Returns the individual failure messages.
     *
     * @return immutable failure list
     */
    public List<String> failures() {
        return failures;
    }
}
