package cn.kycraft.lattice.rendering.models.uml.loaders.sources;

import lombok.Getter;

/**
 * A named source category. A loader can group managers by type object and match the category by its text name.
 */
@Getter
public class SourceType {

    /**
     * Text used by type-name lookups.
     */
    private final String type;

    /**
     * Creates a source category carrying the supplied name.
     *
     * @param type category name
     */
    public SourceType(String type) {
        this.type = type;
    }
}
