package cn.kycraft.lattice.core.compat;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CompatActivationTest {
    @Test
    void adapterActivatesOnlyWhenModAndCapabilityAreBothPresent() {
        assertFalse(CompatActivation.adapterActive(false, false));
        assertFalse(CompatActivation.adapterActive(false, true));
        assertFalse(CompatActivation.adapterActive(true, false));
        assertTrue(CompatActivation.adapterActive(true, true));
    }

    @Test
    void combinationRequestsOnlyTheListedOptionalMods() {
        assertEquals(Set.of(), CompatActivation.requestedMods("none"));
        assertEquals(Set.of("create"), CompatActivation.requestedMods("create"));
        assertEquals(Set.of("iris"), CompatActivation.requestedMods("iris"));
        assertEquals(Set.of("create", "iris"), CompatActivation.requestedMods("create-iris"));
        assertTrue(CompatActivation.requests("create-iris", "create"));
        assertTrue(CompatActivation.requests("create-iris", "iris"));
        assertFalse(CompatActivation.requests("create", "iris"));
        assertFalse(CompatActivation.requests("none", "create"));
    }

    @Test
    void invalidCombinationsFailExplicitly() {
        for (String invalid : new String[]{"", "-", "create-", "-iris", "create--iris",
                "create-IRIS", "create_iris", "none-create"}) {
            assertThrows(IllegalArgumentException.class, () -> CompatActivation.requestedMods(invalid), invalid);
        }
        assertThrows(NullPointerException.class, () -> CompatActivation.requestedMods(null));
    }

    @Test
    void existingCreateMixinPresenceRuleMatchesAdapterActivation() {
        // Create absent: every Create-dependent mixin is skipped.
        assertFalse(CompatActivation.adapterActive(false, false));
        // Create present and supported curve API: adapter path is enabled.
        assertTrue(CompatActivation.adapterActive(true, true));
    }
}
