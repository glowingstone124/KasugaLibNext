package cn.kycraft.lattice.rendering.models.mc.backend.transform;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import cn.kycraft.lattice.rendering.models.uml.dynamic.SkeletonInstance;
import cn.kycraft.lattice.rendering.models.uml.backend.BonePalettePacker;
import cn.kycraft.lattice.rendering.models.uml.backend.gpu.TextureUploadRing;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;
import cn.kycraft.lattice.rendering.models.uml.util.ModelProfiler;
import lombok.Getter;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL31;
import org.lwjgl.system.MemoryUtil;

import java.nio.FloatBuffer;
import java.util.Map;

/** GPU texture-buffer object containing a model skeleton's bone palette. */
public class BoneTransformTBO implements AutoCloseable {

    private static final int FLOATS_PER_BONE = BonePalettePacker.FLOATS_PER_BONE;
    private static final Transform IDENTITY = new Transform();

    @Getter
    private final SkeletonInstance skeleton;

    private final Bone[] bones;
    private final Transform[] bindInverses;

    @Getter
    private final int boneCount;

    @Getter
    private int bufferId = 0;

    private int textureId = 0;
    private long gpuVersion = Long.MIN_VALUE;
    private final TextureUploadRing uploadRing = new TextureUploadRing();

    @Getter
    private FloatBuffer uploadCache;

    @Getter
    private boolean closed = false;

    @Getter
    private long skeletonVersion;

    /**
     * Creates a bone palette buffer for a skeleton instance.
     *
     * @param skeletonInstance skeleton whose palette is uploaded
     */
    public BoneTransformTBO(SkeletonInstance skeletonInstance) {
        this.skeleton = skeletonInstance;
        this.bones = skeletonInstance.getSkeleton().getBones();
        this.bindInverses = new Transform[bones.length];
        this.boneCount = bones.length;
        this.skeletonVersion = skeletonInstance.getVersion();

        Skeleton skl = skeleton.getSkeleton();
        for (int i = 0; i < bones.length; i++) {
            Bone b = bones[i];
            this.bindInverses[i] = skl.getBindingInverse(b);
        }

        stageTransforms();
    }

    /** Stages the current palette and uploads it to the GPU on the render thread. */
    public void uploadTransforms() {
        stageTransforms();
        skeletonVersion = skeleton.getVersion();
        gpuVersion = Long.MIN_VALUE;
        ensureGpuBuffer();
    }

    /** Batch consumers use this palette without allocating/uploading a per-instance GPU copy. */
    private void stageTransforms() {
        if (closed) {
            throw new IllegalStateException("BoneTransformTBO is already closed.");
        }

        if (boneCount == 0) return;

        ensureUploadCache();
        uploadCache.clear();

        Map<Bone, Transform> absolute = skeleton.getAbsoluteTransforms();
        for (int i = 0; i < bones.length; i++) {
            Transform absTransform = absolute.getOrDefault(bones[i], IDENTITY);
            putTransform(uploadCache, absTransform, bindInverses[i]);
        }

        uploadCache.flip();
    }

    /**
     * Returns the texture-buffer object texture id, uploading the current palette when needed.
     *
     * @return OpenGL texture id, or zero when the skeleton has no bones
     */
    public int getTextureId() {
        ensureGpuBuffer();
        // Returning/binding the texture is also a conservative read mark for
        // existing callers that draw outside BackendInstance.
        if (textureId != 0) uploadRing.markSubmitted();
        return textureId;
    }

    private void ensureGpuBuffer() {
        RenderSystem.assertOnRenderThread();
        if (closed) throw new IllegalStateException("BoneTransformTBO is already closed.");
        if (boneCount == 0 || gpuVersion == skeletonVersion) return;
        refreshGpuBuffer();
        gpuVersion = skeletonVersion;
    }

    /** Uploads the staged palette to the current upload-ring buffer. */
    protected void refreshGpuBuffer() {
        textureId = uploadRing.upload(uploadCache);
        bufferId = uploadRing.bufferId();
    }

    /** Marks the current upload-ring slot as submitted to the GPU. */
    public void markSubmitted() { uploadRing.markSubmitted(); }

    /**
     * Binds the bone palette texture to an OpenGL texture unit.
     *
     * @param textureUnit OpenGL texture unit constant
     */
    public void bindToTextureUnit(int textureUnit) {
        RenderSystem.assertOnRenderThread();
        ensureGpuBuffer();
        if (textureId == 0) return;
        GlStateManager._activeTexture(textureUnit);
        GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, textureId);
        uploadRing.markSubmitted();
    }

    /**
     * Reports whether the palette has usable CPU data and remains open.
     *
     * @return {@code true} when the palette can be used
     */
    public boolean isValid() {
        return !closed && boneCount > 0 && uploadCache != null;
    }

    /**
     * Writes one bone transform and its normal matrix to a palette buffer.
     *
     * @param target destination palette buffer
     * @param absTransform absolute animated bone transform
     * @param bindInverse inverse bind transform
     */
    protected static void putTransform(FloatBuffer target, Transform absTransform, Transform bindInverse) {
        BonePalettePacker.put(target, absTransform.transform(), bindInverse.transform(), absTransform.normal());
    }

    /** Updates the staged palette when the skeleton version changes. */
    public void updateForVersion() {
        if (closed) return;
        long currentVersion = skeleton.getVersion();
        if (currentVersion == skeletonVersion) return;

        long uploadStart = ModelProfiler.start();

        if (currentVersion == skeletonVersion + 1 && !skeleton.isLastFullUpdate() && uploadCache != null) {
            // Patch the persistent CPU palette. Each upload-ring slot still receives the complete pose.
            uploadCache.clear();
            skeleton.forEachChangedBone(skeletonVersion, bone -> {
                int index = bone.getIndex();
                uploadCache.position(index * FLOATS_PER_BONE);
                putTransform(uploadCache, skeleton.getAbsoluteTransforms().getOrDefault(bone, IDENTITY), bindInverses[index]);
            });
            uploadCache.clear();
        } else {
            stageTransforms();
        }

        skeletonVersion = currentVersion;
        if (ModelProfiler.enabled()) {
            ModelProfiler.record(
                    "Skinning.cpu.stageBones", uploadStart,
                    "bones=" + boneCount + ", texels=" + (boneCount * 9)
            );
        }
    }

    /** Ensures that the native CPU palette buffer can hold every bone transform. */
    protected void ensureUploadCache() {
        int requiredFloats = boneCount * FLOATS_PER_BONE;
        if (uploadCache != null && uploadCache.capacity() >= requiredFloats) {
            return;
        }
        if (uploadCache != null) {
            MemoryUtil.memFree(uploadCache);
        }
        uploadCache = MemoryUtil.memAllocFloat(requiredFloats);
    }

    /**
     * Releases the GPU upload ring and native upload memory.
     *
     * @throws Exception when the upload ring cannot be closed
     */
    @Override
    public void close() throws Exception {
        if (closed) return;
        uploadRing.close();
        bufferId = 0;
        textureId = 0;
        if (uploadCache != null) {
            MemoryUtil.memFree(uploadCache);
            uploadCache = null;
        }
        closed = true;
    }
}
