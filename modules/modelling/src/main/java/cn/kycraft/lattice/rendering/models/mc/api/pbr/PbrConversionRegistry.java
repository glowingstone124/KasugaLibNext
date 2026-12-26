package cn.kycraft.lattice.rendering.models.mc.api.pbr;

import com.mojang.logging.LogUtils;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;

import java.util.Comparator;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/** Public registry for code-driven or config-backed PBR conversion rules. */
public final class PbrConversionRegistry {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final CopyOnWriteArrayList<Entry> RULES = new CopyOnWriteArrayList<>();

    private PbrConversionRegistry() {}

    /**
     * Registers a conversion rule, replacing any rule with the same identifier.
     * Lower numeric priorities run first, with identifier text breaking ties.
     * @param id unique rule identifier
     * @param priority order in the conversion chain
     * @param rule function called with the material and settings from the preceding rule
     * @return handle that removes the rule currently registered under the identifier
     * @throws NullPointerException if the identifier or rule is null
     */
    public static Registration register(ResourceLocation id, int priority, PbrConversionRule rule) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(rule, "rule");
        unregister(id);
        RULES.add(new Entry(id, priority, rule));
        RULES.sort(Comparator.comparingInt(Entry::priority).thenComparing(entry -> entry.id().toString()));
        return () -> unregister(id);
    }

    /**
     * Removes the rule for an identifier from subsequent conversion passes.
     * @param id identifier to remove
     * @return whether a matching rule was removed
     */
    public static boolean unregister(ResourceLocation id) {
        return RULES.removeIf(entry -> entry.id().equals(id));
    }

    /**
     * Applies rules in order to the supplied defaults. A rule returning null or throwing a
     * runtime exception leaves the previous settings intact and is logged.
     * @param context material being converted
     * @param defaults settings before applying rules
     * @return settings after the rule chain, or the defaults if nothing changed
     * @throws NullPointerException if defaults is null
     */
    public static PbrConversionSettings apply(PbrMaterialContext context, PbrConversionSettings defaults) {
        PbrConversionSettings current = Objects.requireNonNull(defaults, "defaults");
        for (Entry entry : RULES) {
            try {
                PbrConversionSettings result = entry.rule().apply(context, current);
                if (result != null) current = result;
                else LOGGER.warn("PBR conversion rule {} returned null; keeping previous settings", entry.id());
            } catch (RuntimeException exception) {
                LOGGER.warn("PBR conversion rule {} failed; keeping previous settings", entry.id(), exception);
            }
        }
        return current;
    }

    /**
     * Counts the rules currently registered.
     * @return current number of rules
     */
    public static int size() {
        return RULES.size();
    }

    /**
     * Rule removal handle keyed by the registration identifier.
     */
    public interface Registration extends AutoCloseable {
        /**
         * Removes the current rule for this handle's identifier, including a later replacement
         * under the same identifier.
         */
        @Override
        void close();
    }

    private record Entry(ResourceLocation id, int priority, PbrConversionRule rule) {}
}
