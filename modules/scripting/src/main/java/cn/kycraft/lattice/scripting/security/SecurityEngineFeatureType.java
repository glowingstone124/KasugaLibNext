package cn.kycraft.lattice.scripting.security;

import cn.kycraft.lattice.scripting.feature.EngineFeatureType;

/** Feature type for {@link SecurityEngineFeature}. */
public class SecurityEngineFeatureType extends EngineFeatureType<SecurityEngineFeature> {

    /** Shared security feature type instance. */
    public static final SecurityEngineFeatureType INSTANCE = new SecurityEngineFeatureType();

    /** Creates the security feature type. */
    public SecurityEngineFeatureType() {
        super(SecurityEngineFeature.Builder::new);
    }
}
