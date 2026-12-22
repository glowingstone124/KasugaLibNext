package cn.kycraft.lattice.rendering.models.uml.dynamic.fsm;

import cn.kycraft.lattice.rendering.models.uml.math.Transform;

import java.util.HashSet;
import java.util.Set;

/**
 * Cross-fades two {@link Pose} channel snapshots for tick-time composition and render-time sampling.
 * Interior samples interpolate morphs and shared bone transforms. Material frame selections,
 * IK enable switches, and bone visibility prefer one endpoint on either side of the midpoint.
 */
public final class PoseBlend {

    private PoseBlend() {
    }

    /**
     * Blends two poses, retaining the original endpoint object at or beyond its endpoint.
     * Between endpoints, this builds a new pose using the following channel rules:
     * <ul>
     *   <li>Ordinary morph values and factors interpolate separately; an absent contribution
     *       supplies value zero and factor one. When either contribution is a linear weight,
     *       the result interpolates the effective weights ({@code value * factor}).</li>
     *   <li>Shared bone transforms use {@link TransformLerp} and the destination's apply mode.
     *       A bone present at only one endpoint keeps a copy of that endpoint's transform and mode.</li>
     *   <li>Material frames and IK switches prefer the source below {@code 0.5} and the destination
     *       at or above it, using the other endpoint for keys absent on the preferred side.</li>
     *   <li>Bone visibility carries exactly the explicit overrides in the preferred endpoint's map.</li>
     * </ul>
     *
     * @param from source pose
     * @param to destination pose
     * @param alpha cross-fade fraction, from zero at the source to one at the destination
     * @return {@code from} if {@code alpha <= 0}, {@code to} if {@code alpha >= 1},
     *         or a new channel snapshot in between
     */
    public static Pose blend(Pose from, Pose to, float alpha) {
        if (alpha <= 0f) {
            return from;
        }
        if (alpha >= 1f) {
            return to;
        }

        Pose.Builder builder = new Pose.Builder();

        Set<Object> morphKeys = new HashSet<>();
        morphKeys.addAll(from.morphs().keySet());
        morphKeys.addAll(to.morphs().keySet());
        for (Object key : morphKeys) {
            Pose.Morph mf = from.morphs().get(key);
            Pose.Morph mt = to.morphs().get(key);
            float valueFrom = mf != null ? mf.value() : 0f;
            float valueTo = mt != null ? mt.value() : 0f;
            float factorFrom = mf != null ? mf.factor() : 1f;
            float factorTo = mt != null ? mt.factor() : 1f;
            if ((mf != null && mf.unbounded()) || (mt != null && mt.unbounded())) {
                builder.morphWeight(key, lerp(valueFrom * factorFrom, valueTo * factorTo, alpha));
                continue;
            }
            builder.morph(key, lerp(valueFrom, valueTo, alpha), lerp(factorFrom, factorTo, alpha));
        }

        Set<String> boneKeys = new HashSet<>();
        boneKeys.addAll(from.bones().keySet());
        boneKeys.addAll(to.bones().keySet());
        Transform scratch = new Transform();
        TransformLerp.Scratch lerpScratch = new TransformLerp.Scratch(); // reused across bones (one alloc per blend)
        for (String key : boneKeys) {
            Pose.Bone bf = from.bones().get(key);
            Pose.Bone bt = to.bones().get(key);
            ApplyMode applyMode = bt != null ? bt.mode() : (bf != null ? bf.mode() : ApplyMode.REPLACE);
            if (bf != null && bt != null) {
                TransformLerp.lerpInto(bf.transform(), bt.transform(), alpha, scratch, lerpScratch);
                builder.bone(key, scratch, applyMode);
            } else if (bf != null) {
                builder.bone(key, bf.transform(), applyMode);
            } else {
                builder.bone(key, bt.transform(), applyMode);
            }
        }

        Set<Object> frameKeys = new HashSet<>();
        frameKeys.addAll(from.frames().keySet());
        frameKeys.addAll(to.frames().keySet());
        for (Object key : frameKeys) {
            Pose.Frame ff = from.frames().get(key);
            Pose.Frame tf = to.frames().get(key);
            int frame;
            if (alpha < 0.5f) {
                frame = ff != null ? ff.frame() : (tf != null ? tf.frame() : 0);
            } else {
                frame = tf != null ? tf.frame() : (ff != null ? ff.frame() : 0);
            }
            builder.frame(key, frame);
        }

        Set<String> ikKeys = new HashSet<>(from.ikEnabled().keySet());
        ikKeys.addAll(to.ikEnabled().keySet());
        for (String key : ikKeys) {
            Boolean first = from.ikEnabled().get(key), second = to.ikEnabled().get(key);
            builder.ikEnabled(key, alpha < 0.5f ? (first != null ? first : second)
                    : (second != null ? second : first));
        }
        Pose visibility = alpha < 0.5f ? from : to;
        visibility.boneVisibility().forEach(builder::boneVisible);
        return builder.build();
    }

    /**
     * Linearly interpolates or extrapolates two scalar values without clamping the fraction.
     *
     * @param a value at fraction zero
     * @param b value at fraction one
     * @param t interpolation fraction
     * @return {@code a + (b - a) * t}
     */
    public static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
