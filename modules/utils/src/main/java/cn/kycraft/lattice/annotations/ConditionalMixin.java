package cn.kycraft.lattice.annotations;

import java.lang.annotation.*;

/**
 * Applies a Mixin configuration only when its {@link MixinCondition} matches the runtime
 * environment.
 *
 * <p>The condition class is instantiated before the mixin is applied, allowing optional
 * integrations to stay inert when their target mod is absent.</p>
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE})
public @interface ConditionalMixin {
    /**
     * Condition class evaluated before this mixin is applied.
     *
     * @return the condition implementation
     */
    Class<? extends MixinCondition> condition();
}
