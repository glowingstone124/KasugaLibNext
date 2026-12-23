package cn.kycraft.lattice.inject.auto_configure;

import java.util.ArrayList;
import java.util.List;

/** Collects and evaluates dependency-injection point matchers. */
public class InjectionPointDiscovery {
    List<InjectPointMatcher<?>> injectPointMatchers = new ArrayList<>();

    /** Creates an empty injection-point discovery. */
    public InjectionPointDiscovery() {}

    /** Adds the next injection-point matcher extension. */
    public void addMatcher() {}

    /**
     * Returns the discovered injection-point result.
     *
     * @return discovery result
     */
    public InjectPointDiscoveryResult discovery() {
        return new InjectPointDiscoveryResult();
    }
}
