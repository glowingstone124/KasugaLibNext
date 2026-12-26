package cn.kycraft.lattice.rendering.models.mc.api.pbr;

/**
 * Converts one material's current bake settings. The registry supplies the same source material
 * to each rule in priority order. A non-null result becomes the next rule's input; a null result
 * or a runtime exception leaves the previous settings in place.
 */
@FunctionalInterface
public interface PbrConversionRule {
    /**
     * Return the settings to pass to the next rule and ultimately to the baker.
     * Return {@code current} to keep the previous result.
     *
     * @param context source material being converted
     * @param current settings produced so far, or the initial defaults for the first rule
     * @return settings for the next step in the conversion chain
     */
    PbrConversionSettings apply(PbrMaterialContext context, PbrConversionSettings current);
}
