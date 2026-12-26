package cn.kycraft.lattice.registration.core;

import cn.kycraft.lattice.registration.stages.RegistrationStage;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * Type-carrying view of one registration stage.
 *
 * <p>Dispatch delivers a single stage at a time. Registrations inspect the stage with
 * {@link #onStage(RegistrationStage, Consumer)}; the consumer only runs when the stage
 * matches, and receives the narrowed payload type {@code T} without an explicit cast.</p>
 *
 * @param <L> the payload type carried by this context
 */
public class RegisterContext<L> {
    private RegistrationStage<L> stage;

    private L value;

    /**
     * Keeps the stage and its payload together for dispatch. Construction does not run any
     * handlers; matching callbacks receive the supplied payload, including a null payload.
     *
     * @param stage stage associated with the payload
     * @param context payload delivered to a callback for this stage
     */
    public RegisterContext(RegistrationStage<L> stage, L context) {
        this.value = context;
        this.stage = stage;
    }

    /**
     * Compares the supplied stage to the stored stage with {@link Objects#equals(Object, Object)}.
     * On a match, calls the consumer immediately with the original payload; otherwise does nothing.
     *
     * @param stage the stage to match
     * @param consumer the action receiving the typed stage payload
     * @param <T> the payload type of {@code stage}
     */
    public <T> void onStage(RegistrationStage<T> stage, Consumer<T> consumer) {
        if(Objects.equals(stage, this.stage)) {
            //noinspection unchecked
            consumer.accept((T) value);
        }
    }

    /**
     * Returns the stage that produced this context.
     *
     * @return the current registration stage
     */
    public RegistrationStage<?> getStage() {
        return stage;
    }
}
