package cn.kycraft.lattice.resource.model;

import cn.kycraft.lattice.resource.category.ResourceCategory;

import java.io.File;
import java.nio.file.Path;

/**
 * A module file together with the category and namespace used to compile it.
 *
 * @param category category that maps and transforms the file
 * @param relativePath path relative to the category folder
 * @param file source file on disk
 * @param namespace output namespace assigned to the file
 */
public record SourceResource(ResourceCategory category, Path relativePath, File file, String namespace) {}
