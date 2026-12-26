package cn.kycraft.lattice.rendering.models.uml.structure.basic;

import cn.kycraft.lattice.rendering.models.uml.math.binding.BoneBindingFunc;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.data.BoneBindingData;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.data.BoneData;
import cn.kycraft.lattice.structure.Pair;
import lombok.Getter;
import lombok.NonNull;
import org.jetbrains.annotations.Nullable;

/**
 * The bone influences and deformation function attached to a model vertex. The constructor
 * clones the influence array and normalizes a nonempty set of weights if their sum differs
 * from one by more than {@code 1e-7}.
 */
@Getter
public class BoneBinding {

    private final Pair<Bone, Float>[] weights;

    @Nullable
    private final BoneBindingData data;

    @Getter
    @NonNull
    private final BoneBindingFunc func;

    /**
     * Creates a binding from ordered bone/weight pairs. Empty arrays represent no influences;
     * nonempty arrays require finite, nonnegative weights with a positive total. Normalization
     * replaces entries in the binding's array without modifying the caller's array.
     *
     * @param weights ordered bone and weight pairs
     * @param func vertex deformation function
     * @param data optional format-specific binding metadata
     * @throws IllegalArgumentException if a weight is negative or non-finite, or a nonempty array has no finite positive total
     */
    public BoneBinding(Pair<Bone, Float>[] weights, BoneBindingFunc func, BoneBindingData data) {
        this.weights = weights.clone();
        this.data = data;
        this.func = func;
        if (this.weights.length < 1) return;
        double sum = 0.0;
        for (Pair<Bone, Float> weight : this.weights) {
            float value = weight.getSecond();
            if (!Float.isFinite(value) || value < 0f) {
                throw new IllegalArgumentException("Bone weights must be finite and non-negative");
            }
            sum += value;
        }
        if (!(sum > 0.0) || !Double.isFinite(sum)) {
            throw new IllegalArgumentException("Bone weights must have a finite positive sum");
        }
        if (Math.abs(sum - 1.0) <= 1.0e-7) return;
        for (int i = 0; i < this.weights.length; i++) {
            Pair<Bone, Float> weight = this.weights[i];
            this.weights[i] = Pair.of(weight.getFirst(), (float) (weight.getSecond() / sum));
        }
    }
}
