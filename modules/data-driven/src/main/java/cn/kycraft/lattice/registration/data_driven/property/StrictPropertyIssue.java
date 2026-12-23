package cn.kycraft.lattice.registration.data_driven.property;

import java.util.Objects;

/**
 * One side-effect-free strict property validation failure.
 *
 * @param relativeJsonPointer JSON pointer relative to the property root
 * @param message human-readable validation message
 */
public record StrictPropertyIssue(String relativeJsonPointer, String message) {
    /** Validates one strict property issue. */
    public StrictPropertyIssue {
        Objects.requireNonNull(relativeJsonPointer, "relativeJsonPointer");
        Objects.requireNonNull(message, "message");
    }
}
