package cn.kycraft.lattice.rendering.output;

/**
 * Borrowed read-only OpenGL color handles, shared between a view's consumers.
 * Bottom-left origin, no depth. IDs are GPU handles, not CPU memory addresses;
 * do not write, resize or delete these objects. The GL API cannot enforce this contract.
 *
 * @param framebufferId OpenGL framebuffer handle for reading the completed color image
 * @param textureId OpenGL texture handle for sampling that image
 * @param width image width in pixels
 * @param height image height in pixels
 */
public record FrameTexture(int framebufferId, int textureId, int width, int height) {}
