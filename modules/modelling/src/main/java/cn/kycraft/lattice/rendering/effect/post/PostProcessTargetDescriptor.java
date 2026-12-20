package cn.kycraft.lattice.rendering.effect.post;

import net.minecraft.resources.ResourceLocation;

import java.util.Objects;
import java.util.List;

/**
 * Immutable allocation policy for a reusable post-processing texture target.
 *
 * @param id reuse key within the view's target pool
 * @param sizeMode whether dimensions are pixels or reference-viewport scale factors
 * @param width positive finite width in the units defined by the size mode
 * @param height positive finite height in the units defined by the size mode
 * @param useDepth whether to allocate a depth attachment
 * @param filter sampling filter for the target texture
 * @param clearRed red clear component
 * @param clearGreen green clear component
 * @param clearBlue blue clear component
 * @param clearAlpha alpha clear component
 * @param colorAttachments one to eight color formats in attachment index order, copied into an immutable list
 */
public record PostProcessTargetDescriptor(
        ResourceLocation id,
        SizeMode sizeMode,
        float width,
        float height,
        boolean useDepth,
        TextureFilter filter,
        float clearRed,
        float clearGreen,
        float clearBlue,
        float clearAlpha,
        List<ColorFormat> colorAttachments
) {
    /**
     * Checks dimensions and retains a snapshot of the ordered color formats.
     *
     * @throws NullPointerException if the ID, size mode, filter, format list, or a format is null
     * @throws IllegalArgumentException if a dimension is nonfinite or nonpositive, or the attachment count is outside one to eight
     */
    public PostProcessTargetDescriptor {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(sizeMode, "sizeMode");
        Objects.requireNonNull(filter, "filter");
        colorAttachments = List.copyOf(colorAttachments);
        if (colorAttachments.isEmpty() || colorAttachments.size() > 8) {
            throw new IllegalArgumentException("A target requires between one and eight color attachments");
        }
        if (!Float.isFinite(width) || !Float.isFinite(height) || !(width > 0) || !(height > 0)) {
            throw new IllegalArgumentException("Post-process target dimensions must be positive");
        }
    }

    /** Retains the single RGBA8 attachment allocation policy of the original API. */
    public PostProcessTargetDescriptor(ResourceLocation id, SizeMode sizeMode, float width, float height,
                                       boolean useDepth, TextureFilter filter,
                                       float clearRed, float clearGreen, float clearBlue, float clearAlpha) {
        this(id, sizeMode, width, height, useDepth, filter, clearRed, clearGreen, clearBlue, clearAlpha,
                List.of(ColorFormat.RGBA8));
    }

    /**
     * Starts a full-viewport descriptor with one RGBA8 attachment, nearest filtering,
     * transparent black clear color, and no depth attachment.
     *
     * @param id reuse key within the view's target pool
     * @return a builder with the default allocation policy
     */
    public static Builder builder(ResourceLocation id) {
        return new Builder(id);
    }

    /**
     * Copies this allocation policy under another reuse key.
     *
     * @param newId reuse key of the copied descriptor
     * @return a descriptor with the same allocation settings and the new ID
     */
    public PostProcessTargetDescriptor withId(ResourceLocation newId) {
        return new PostProcessTargetDescriptor(
                Objects.requireNonNull(newId, "newId"), sizeMode, width, height, useDepth, filter,
                clearRed, clearGreen, clearBlue, clearAlpha, colorAttachments
        );
    }

    /**
     * Resolves the width in pixels, rounding to the nearest integer with a minimum of one.
     *
     * @param referenceWidth width of the reference viewport in pixels, used in relative mode
     * @return the allocation width in pixels
     */
    public int resolveWidth(int referenceWidth) {
        return sizeMode == SizeMode.SCREEN_RELATIVE
                ? Math.max(1, Math.round(referenceWidth * width))
                : Math.max(1, Math.round(width));
    }

    /**
     * Resolves the height in pixels, rounding to the nearest integer with a minimum of one.
     *
     * @param referenceHeight height of the reference viewport in pixels, used in relative mode
     * @return the allocation height in pixels
     */
    public int resolveHeight(int referenceHeight) {
        return sizeMode == SizeMode.SCREEN_RELATIVE
                ? Math.max(1, Math.round(referenceHeight * height))
                : Math.max(1, Math.round(height));
    }

    /**
     * Units used to resolve the requested target dimensions.
     */
    public enum SizeMode {
        /**
         * Dimensions are scale factors relative to the reference viewport.
         */
        SCREEN_RELATIVE,
        /**
         * Dimensions are fixed pixel counts.
         */
        FIXED
    }

    /** OpenGL core formats, without requiring an active context to describe a graph. */
    public enum ColorFormat {
        /**
         * Four normalized unsigned eight-bit channels.
         */
        RGBA8(0x8058, 0x1401),
        /**
         * Four 16-bit floating-point channels.
         */
        RGBA16F(0x881A, 0x1406),
        /**
         * Four 32-bit floating-point channels.
         */
        RGBA32F(0x8814, 0x1406);

        private final int internalFormat, pixelType;
        ColorFormat(int internalFormat, int pixelType) {
            this.internalFormat = internalFormat;
            this.pixelType = pixelType;
        }
        /**
         * Returns the OpenGL sized internal texture format.
         *
         * @return the format passed to texture storage allocation
         */
        public int internalFormat() { return internalFormat; }
        /**
         * Returns the OpenGL type used for pixel components.
         *
         * @return the component type constant
         */
        public int pixelType() { return pixelType; }
    }

    /**
     * Sampling filter used for the target texture.
     */
    public enum TextureFilter {
        /**
         * Samples the nearest texel.
         */
        NEAREST(0x2600),
        /**
         * Interpolates neighboring texels.
         */
        LINEAR(0x2601);

        private final int glConstant;

        TextureFilter(int glConstant) {
            this.glConstant = glConstant;
        }

        /**
         * Returns the OpenGL texture-filter constant.
         *
         * @return the nearest or linear filter constant
         */
        public int glConstant() {
            return glConstant;
        }
    }

    /**
     * Collects reusable target settings and validates them when built.
     */
    public static final class Builder {
        private final ResourceLocation id;
        private SizeMode sizeMode = SizeMode.SCREEN_RELATIVE;
        private float width = 1.0f;
        private float height = 1.0f;
        private boolean useDepth;
        private TextureFilter filter = TextureFilter.NEAREST;
        private float clearRed;
        private float clearGreen;
        private float clearBlue;
        private float clearAlpha;
        private List<ColorFormat> colorAttachments = List.of(ColorFormat.RGBA8);

        private Builder(ResourceLocation id) {
            this.id = Objects.requireNonNull(id, "id");
        }

        /**
         * Uses the same scale factor on both viewport axes.
         *
         * @param scale positive finite scale factor relative to the reference viewport
         * @return this builder
         */
        public Builder screenScale(float scale) {
            return screenScale(scale, scale);
        }

        /**
         * Uses independent scale factors for the reference viewport axes.
         *
         * @param widthScale positive finite width scale
         * @param heightScale positive finite height scale
         * @return this builder
         */
        public Builder screenScale(float widthScale, float heightScale) {
            sizeMode = SizeMode.SCREEN_RELATIVE;
            width = widthScale;
            height = heightScale;
            return this;
        }

        /**
         * Uses fixed dimensions in pixels regardless of the reference viewport size.
         *
         * @param width positive width in pixels
         * @param height positive height in pixels
         * @return this builder
         */
        public Builder fixedSize(int width, int height) {
            sizeMode = SizeMode.FIXED;
            this.width = width;
            this.height = height;
            return this;
        }

        /**
         * Selects whether to include a depth attachment.
         *
         * @param value true to allocate depth with the color attachments
         * @return this builder
         */
        public Builder useDepth(boolean value) {
            useDepth = value;
            return this;
        }

        /**
         * Sets the target texture's sampling filter.
         *
         * @param value nonnull filter to use
         * @return this builder
         */
        public Builder filter(TextureFilter value) {
            filter = Objects.requireNonNull(value, "filter");
            return this;
        }

        /**
         * Sets the color formats in attachment-index order.
         *
         * @param formats one to eight nonnull formats, snapshotted at this call
         * @return this builder
         */
        public Builder colorAttachments(ColorFormat... formats) {
            colorAttachments = List.of(formats);
            return this;
        }

        /**
         * Sets the color used when clearing the target.
         *
         * @param red red component
         * @param green green component
         * @param blue blue component
         * @param alpha alpha component
         * @return this builder
         */
        public Builder clearColor(float red, float green, float blue, float alpha) {
            clearRed = red;
            clearGreen = green;
            clearBlue = blue;
            clearAlpha = alpha;
            return this;
        }

        /**
         * Creates a descriptor snapshot of the current builder settings.
         *
         * @return a validated immutable descriptor
         * @throws IllegalArgumentException if dimensions are nonfinite or nonpositive, or the attachment count is outside one to eight
         */
        public PostProcessTargetDescriptor build() {
            return new PostProcessTargetDescriptor(
                    id, sizeMode, width, height, useDepth, filter,
                    clearRed, clearGreen, clearBlue, clearAlpha, colorAttachments
            );
        }
    }
}
