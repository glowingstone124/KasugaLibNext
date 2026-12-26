package cn.kycraft.lattice.rendering.models.uml.structure.skeleton;

import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.data.AnchorData;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.data.BoneData;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.BoneBinding;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.data.BoneBindingData;
import lombok.Getter;
import lombok.NonNull;
import lombok.Setter;
import org.jetbrains.annotations.Nullable;

/**
 * A named attachment on an authored skeleton, pairing an anchor transform with the
 * bone binding that positions it. The optional data belongs to the model format.
 */
@Getter
public class Anchor {

    @NonNull
    private final String name;

    @NonNull
    private final BoneBinding binding;

    @NonNull
    @Setter
    private Transform transform;

    @Nullable
    private final AnchorData data;

    /**
     * Stores the supplied binding, transform and optional format data by reference.
     * Construction alone does not register the anchor with a skeleton.
     *
     * @param name lookup name for this attachment
     * @param binding bone influences and deformation function
     * @param transform authored anchor transform
     * @param data optional format-specific attachment data
     */
    public Anchor(@NonNull String name, @NonNull BoneBinding binding, @NonNull Transform transform, @Nullable AnchorData data) {
        this.name = name;
        this.binding = binding;
        this.transform = transform;
        this.data = data;
    }
}
