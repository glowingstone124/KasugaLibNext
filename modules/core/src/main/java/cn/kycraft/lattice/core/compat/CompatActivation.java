package cn.kycraft.lattice.core.compat;

import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Pure enable/disable and combination rules for optional compatibility adapters.
 *
 * <p>Startup code consults these decisions before probing or loading an optional
 * adapter class. The rules do not touch Minecraft or mod-loader types, so they
 * can be verified without starting a client.
 */
public final class CompatActivation {
    /** Combination value with no optional compatibility adapters enabled. */
    public static final String NONE = "none";

    private CompatActivation() {
    }

    /**
     * An optional adapter may activate only when its mod is present and its
     * isolated capability probe succeeded. A present mod with a missing or
     * incompatible adapter stays disabled instead of failing startup.
     */
    public static boolean adapterActive(boolean modPresent, boolean capabilityAvailable) {
        return modPresent && capabilityAvailable;
    }

    /**
     * Expected optional mods for a compatibility combination string such as
     * {@code none}, {@code create}, {@code iris} or {@code create-iris}.
     * Future single-token mod ids extend the same hyphen-separated grammar,
     * with covering-array generation bounded in {@code .github/ci/pipeline.py}.
     */
    public static Set<String> requestedMods(String combination) {
        Objects.requireNonNull(combination, "combination");
        if (NONE.equals(combination)) {
            return Set.of();
        }
        if (combination.isEmpty() || combination.startsWith("-") || combination.endsWith("-")) {
            throw new IllegalArgumentException("Invalid compatibility combination: " + combination);
        }
        Set<String> mods = new LinkedHashSet<>();
        for (String token : combination.split("-", -1)) {
            if (!token.matches("[a-z][a-z0-9]*") || NONE.equals(token) || !mods.add(token)) {
                throw new IllegalArgumentException("Invalid compatibility combination: " + combination);
            }
        }
        return Set.copyOf(mods);
    }

    /** True when the combination requests the given optional mod id. */
    public static boolean requests(String combination, String modId) {
        Objects.requireNonNull(modId, "modId");
        return requestedMods(combination).contains(modId);
    }
}
