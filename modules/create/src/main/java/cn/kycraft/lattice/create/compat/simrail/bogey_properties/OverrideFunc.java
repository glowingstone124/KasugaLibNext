package cn.kycraft.lattice.create.compat.simrail.bogey_properties;


public interface OverrideFunc<T> {
    void override(com.crystaelix.simurail.api.bogey.BogeyType type, T value);

    public static interface Int extends OverrideFunc<Integer> {}

    // The nested names shadow java.lang.Double inside implementing classes, so the type
    // arguments must stay fully qualified here (otherwise T binds to the interface itself).
    public static interface Double extends OverrideFunc<java.lang.Double> {}

    public static interface DoubleArray extends OverrideFunc<java.lang.Double[]> {}
}
