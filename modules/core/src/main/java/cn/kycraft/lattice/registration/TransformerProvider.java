package cn.kycraft.lattice.registration;

import cn.kycraft.lattice.registration.core.ModifierType;

/**
 * Applies a typed modifier channel to an input value. Registration-tree providers use
 * inherited configuration together with the channel's local modifiers.
 */
public interface TransformerProvider {
    /**
     * Evaluates the channel for the given starting value.
     *
     * @param <L> value type of the channel
     * @param modifierType channel selecting the modifiers to apply
     * @param element input value for the transformation
     * @return the resulting value
     */
    public <L> L transform(ModifierType<L> modifierType, L element);
}
