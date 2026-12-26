package cn.kycraft.lattice.resource.transformer;

import cn.kycraft.lattice.resource.model.LoadedResource;
import cn.kycraft.lattice.resource.model.SourceResource;

import java.util.Set;

/** Transforms a group of resources that share one compiled target path. */
public interface Transformer extends Comparable<Transformer> {

    /**
     * Returns the ascending order in which this transformer runs.
     *
     * @return transformer priority
     */
    int getPriority();

    /**
     * Reports whether this transformer applies to the current source group.
     *
     * @param resources source resources sharing one target path
     * @return {@code true} when this transformer should run
     */
    boolean shouldTransform(Set<SourceResource> resources);

    /**
     * Transforms the currently loaded resources.
     *
     * @param loadedResources resources to transform
     * @return transformed resources
     */
    Set<LoadedResource> transform(Set<LoadedResource> loadedResources);

    /**
     * Orders stages by ascending priority, then by fully qualified implementation class name. Instances of the same class and priority have equal ordering keys.
     *
     * @param other stage to compare
     * @return negative, zero or positive according to the pipeline ordering
     */
    @Override
    default int compareTo(Transformer other) {
        int cmp = Integer.compare(this.getPriority(), other.getPriority());
        if (cmp != 0) return cmp;
        return this.getClass().getName().compareTo(other.getClass().getName());
    }
}
