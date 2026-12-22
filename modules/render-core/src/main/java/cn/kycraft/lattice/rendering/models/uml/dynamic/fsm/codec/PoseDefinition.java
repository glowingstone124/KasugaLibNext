package cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.codec;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.ApplyMode;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.Pose;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import org.joml.Vector3f;

import java.util.List;
import java.util.Map;

/**
 * A data-driven target for morphs, bones and material frames, with optional IK and visibility overrides.
 * The definition retains the supplied collections. {@link #toPose()} reads their current contents
 * and creates a runtime snapshot.
 *
 * @param morphs morph values keyed by channel name
 * @param bones bone transform targets, processed in list order when building a pose
 * @param frames material frame selections, processed in list order when building a pose
 * @param ikEnabled requested enable states keyed by effective IK chain identifier
 * @param boneVisibility visibility keyed by bone name or alias, with {@code true} to show a bone
 */
public record PoseDefinition(
        Map<String, Float> morphs,
        List<BoneDefinition> bones,
        List<FrameDefinition> frames,
        Map<String, Boolean> ikEnabled,
        Map<String, Boolean> boneVisibility
) {

    /**
     * Creates a definition with morph, bone and frame targets and empty override maps.
     *
     * @param morphs morph values keyed by channel name
     * @param bones bone transform targets
     * @param frames material frame selections
     */
    public PoseDefinition(Map<String, Float> morphs, List<BoneDefinition> bones, List<FrameDefinition> frames) {
        this(morphs, bones, frames, Map.of());
    }

    /**
     * Creates a definition with IK overrides and an empty visibility map.
     *
     * @param morphs morph values keyed by channel name
     * @param bones bone transform targets
     * @param frames material frame selections
     * @param ikEnabled requested enable states keyed by effective IK chain identifier
     */
    public PoseDefinition(Map<String, Float> morphs, List<BoneDefinition> bones, List<FrameDefinition> frames,
                          Map<String, Boolean> ikEnabled) {
        this(morphs, bones, frames, ikEnabled, Map.of());
    }

    /**
     * Shared definition with empty morph, bone, frame, IK and visibility collections.
     */
    public static final PoseDefinition EMPTY = new PoseDefinition(Map.of(), List.of(), List.of());

    /**
     * Reads and writes the optional {@code morphs}, {@code bones}, {@code frames}, {@code ik_enabled}
     * and {@code bone_visibility} fields. The corresponding collection is empty when a field is omitted.
     */
    public static final Codec<PoseDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.unboundedMap(Codec.STRING, Codec.FLOAT).optionalFieldOf("morphs", Map.of()).forGetter(PoseDefinition::morphs),
            BoneDefinition.CODEC.listOf().optionalFieldOf("bones", List.of()).forGetter(PoseDefinition::bones),
            FrameDefinition.CODEC.listOf().optionalFieldOf("frames", List.of()).forGetter(PoseDefinition::frames),
            Codec.unboundedMap(Codec.STRING, Codec.BOOL).optionalFieldOf("ik_enabled", Map.of()).forGetter(PoseDefinition::ikEnabled),
            Codec.unboundedMap(Codec.STRING, Codec.BOOL).optionalFieldOf("bone_visibility", Map.of())
                    .forGetter(PoseDefinition::boneVisibility)
    ).apply(instance, PoseDefinition::new));

    /**
     * Builds a runtime target for a state machine or a directly controlled model.
     * Morph values use a factor of one. Each bone matrix composes translation, XYZ rotation in degrees
     * and scale in that order, and {@link ApplyMode#byName(String)} resolves its application mode.
     * For repeated bone names or material keys, the last entry in the corresponding list wins.
     *
     * @return a pose with unmodifiable channel maps built from the definition's current values
     */
    public Pose toPose() {
        Pose.Builder pose = new Pose.Builder();
        ikEnabled.forEach(pose::ikEnabled);
        boneVisibility.forEach(pose::boneVisible);
        morphs.forEach((name, value) -> pose.morph(name, value, 1f));
        for (BoneDefinition bone : bones) {
            Vector3f translate = bone.transform().translate();
            Vector3f rotate = bone.transform().rotate();
            Vector3f scale = bone.transform().scale();
            Transform transform = new Transform().translate(translate.x, translate.y, translate.z)
                    .rotate(rotate.x, rotate.y, rotate.z, true).scale(scale.x, scale.y, scale.z);
            pose.bone(bone.name(), transform, ApplyMode.byName(bone.mode()));
        }
        for (FrameDefinition frame : frames) pose.frame(frame.material(), frame.frame());
        return pose.build();
    }

    /**
     * A target for one named bone.
     *
     * @param name the bone name or alias
     * @param transform the supplied transform definition, retained by reference
     * @param mode the serialized apply mode, resolved when building a runtime pose
     */
    public record BoneDefinition(
            String name,
            TransformDefinition transform,
            String mode
    ) {
        /**
         * Reads and writes the required {@code name} and {@code transform} fields and optional
         * {@code mode}, which defaults to {@code replace}.
         */
        public static final Codec<BoneDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("name").forGetter(BoneDefinition::name),
                TransformDefinition.CODEC.fieldOf("transform").forGetter(BoneDefinition::transform),
                Codec.STRING.optionalFieldOf("mode", "replace").forGetter(BoneDefinition::mode)
        ).apply(instance, BoneDefinition::new));
    }

    /**
     * A frame selection keyed by a material reference.
     *
     * @param material the key carried into the runtime pose for the material resolver
     * @param frame the requested frame index
     */
    public record FrameDefinition(
            String material,
            int frame
    ) {
        /**
         * Reads and writes a frame selection using the required {@code material} string and
         * {@code frame} integer.
         */
        public static final Codec<FrameDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("material").forGetter(FrameDefinition::material),
                Codec.INT.fieldOf("frame").forGetter(FrameDefinition::frame)
        ).apply(instance, FrameDefinition::new));
    }
}
