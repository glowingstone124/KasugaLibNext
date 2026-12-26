package cn.kycraft.lattice.create.compat.simrail;

import cn.kycraft.lattice.create.CreateModBeans;
import cn.kycraft.lattice.create.compat.CompatEntry;
import cn.kycraft.lattice.registration.core.RegisterContextRegistry;
import cn.kycraft.lattice.registration.stages.RegistrationStage;
import io.micronaut.context.annotation.Context;
import jakarta.inject.Inject;

import java.util.ArrayList;
import java.util.List;

/** Micronaut instantiates this bean for every Create installation, including those without Simurail. */
@Context
@CreateModBeans
final class SimrailRegistration {
    private static final List<Runnable> PENDING = new ArrayList<>();
    private static volatile boolean registrationComplete;

    @Inject
    SimrailRegistration(RegisterContextRegistry contextRegistry) {
        if (!CompatEntry.simrailEnabled()) {
            return;
        }
        contextRegistry.registerBefore(
                RegisterContextRegistry.Side.COMMON,
                RegistrationStage.REGISTER_CAPABILITIES,
                (registry, ignored) -> drain()
        );
    }

    static void defer(Runnable action) {
        if (registrationComplete) {
            action.run();
            return;
        }
        PENDING.add(action);
    }

    private static void drain() {
        registrationComplete = true;
        for (Runnable pending : PENDING) {
            pending.run();
        }
        PENDING.clear();
    }
}
