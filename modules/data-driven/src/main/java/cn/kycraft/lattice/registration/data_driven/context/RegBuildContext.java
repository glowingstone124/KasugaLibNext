package cn.kycraft.lattice.registration.data_driven.context;

import cn.kycraft.lattice.registration.Reg;
import cn.kycraft.lattice.registration.data_driven.pipeline.PreparedArtifacts;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;

import java.util.LinkedHashMap;
import java.util.Map;

/** Build context with registry-group and registration lookup stores. */
public class RegBuildContext extends BuildContext {

    private final Map<String, JsonRegistryGroup> registryGroups = new LinkedHashMap<>();
    private final Map<String, ResourceLocation> registryGroupCreativeTabs = new LinkedHashMap<>();
    private final Map<String, Map<String, Reg<?, ?>>> regStore = new LinkedHashMap<>();

    /**
     * Creates a legacy registration context.
     *
     * @param modId host mod id
     * @param rootGroup root registration group
     */
    public RegBuildContext(String modId, JsonRegistryGroup rootGroup) {
        super(modId, rootGroup);
    }

    /**
     * Creates a registration context with an explicit strict-mode flag.
     *
     * @param modId host mod id
     * @param rootGroup root registration group
     * @param strict whether strict validation is active
     */
    public RegBuildContext(String modId, JsonRegistryGroup rootGroup, boolean strict) {
        super(modId, rootGroup, strict);
    }

    /**
     * Creates a registration context with prepared artifacts.
     *
     * @param modId host mod id
     * @param rootGroup root registration group
     * @param strict whether strict validation is active
     * @param artifacts prepared artifacts
     */
    public RegBuildContext(
            String modId,
            JsonRegistryGroup rootGroup,
            boolean strict,
            PreparedArtifacts artifacts
    ) {
        super(modId, rootGroup, strict, artifacts);
    }

    // --- RegistryGroup ---

    /**
     * Stores a registry group by id.
     *
     * @param id group id
     * @param group group to store
     */
    public void putRegistryGroup(String id, JsonRegistryGroup group) {
        registryGroups.put(id, group);
    }

    /**
     * Returns a registry group by id, or {@code null} when absent.
     *
     * @param id group id
     * @return stored group, or {@code null}
     */
    public JsonRegistryGroup getRegistryGroup(String id) {
        return registryGroups.get(id);
    }

    /**
     * Stores the creative tab inherited by a registry group.
     *
     * @param groupId group id
     * @param tab creative-tab id
     */
    public void setRegistryGroupCreativeTab(String groupId, ResourceLocation tab) {
        registryGroupCreativeTabs.put(groupId, tab);
    }

    /**
     * Returns a registry group's inherited creative tab, or {@code null}.
     *
     * @param groupId group id
     * @return creative-tab id, or {@code null}
     */
    public ResourceLocation getRegistryGroupCreativeTab(String groupId) {
        return registryGroupCreativeTabs.get(groupId);
    }

    // --- Reg ---

    /**
     * Stores a registration by handler type and raw id.
     *
     * @param typeName handler type name
     * @param id raw registration id
     * @param reg registration to store
     */
    public void putReg(String typeName, String id, Reg<?, ?> reg) {
        regStore.computeIfAbsent(typeName, k -> new LinkedHashMap<>()).put(id, reg);
    }

    /**
     * Returns a stored registration, or {@code null} when absent.
     *
     * @param typeName handler type name
     * @param id raw registration id
     * @return stored registration, or {@code null}
     */
    public Reg<?, ?> getReg(String typeName, String id) {
        Map<String, Reg<?, ?>> map = regStore.get(typeName);
        return map != null ? map.get(id) : null;
    }

    /**
     * Returns a stored block registration, or {@code null} when absent.
     *
     * @param id raw block registration id
     * @return stored block registration, or {@code null}
     */
    @SuppressWarnings("unchecked")
    public Reg<?, Block> getBlockReg(String id) {
        return (Reg<?, Block>) getReg("blocks", id);
    }
}
