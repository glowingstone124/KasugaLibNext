package cn.kycraft.lattice.resource.model;

/**
 * Resource bytes loaded for a transformation pipeline.
 *
 * @param source source resource, or {@code null} for a generated result
 * @param data resource bytes
 */
public record LoadedResource(SourceResource source, byte[] data) {}
