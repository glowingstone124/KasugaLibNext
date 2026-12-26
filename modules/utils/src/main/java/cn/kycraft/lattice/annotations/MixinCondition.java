package cn.kycraft.lattice.annotations;

/** Decides whether a conditionally declared Mixin should be enabled. */
@FunctionalInterface
public interface MixinCondition {
    /**
     * Evaluates the current runtime environment.
     *
     * @return {@code true} when the associated Mixin may be applied
     */
    public boolean shouldEnableMixin();
}
