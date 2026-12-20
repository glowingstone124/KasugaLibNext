package cn.kycraft.lattice.registration.data_driven.context;

import cn.kycraft.lattice.registration.Reg;
import cn.kycraft.lattice.registration.data_driven.pipeline.PreparedArtifacts;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Build context that tracks registration groups, their creative tabs, and registration handles
 * while applying a mod's data-driven definitions.
 *
 * <p>Handlers can resolve registrations that earlier definitions have put into this context.
 * Entries are scoped to the build; recording a handle here does not itself register it in Minecraft.
 */
public class RegBuildContext extends BuildContext {

    private final Map<String, JsonRegistryGroup> registryGroups = new LinkedHashMap<>();
    private final Map<String, ResourceLocation> registryGroupCreativeTabs = new LinkedHashMap<>();
    private final Map<String, Map<String, Reg<?, ?>>> regStore = new LinkedHashMap<>();

    /**
     * Creates a context in the default validation mode.
     *
     * @param modId the mod namespace for this build
     * @param rootGroup the root of the registration tree
     */
    public RegBuildContext(String modId, JsonRegistryGroup rootGroup) {
        super(modId, rootGroup);
    }

    /**
     * Creates a context with explicit validation mode.
     *
     * @param modId the mod namespace for this build
     * @param rootGroup the root of the registration tree
     * @param strict whether the build uses strict validation
     */
    public RegBuildContext(String modId, JsonRegistryGroup rootGroup, boolean strict) {
        super(modId, rootGroup, strict);
    }

    /**
     * Creates a context with explicit validation mode and prepared build artifacts.
     *
     * @param modId the mod namespace for this build
     * @param rootGroup the root of the registration tree
     * @param strict whether the build uses strict validation
     * @param artifacts the artifacts prepared for this build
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
     * Records a group for later lookup by ID, replacing any previous entry.
     *
     * @param id the lookup key
     * @param group the registration group
     */
    public void putRegistryGroup(String id, JsonRegistryGroup group) {
        registryGroups.put(id, group);
    }

    /**
     * Looks up a group by its exact key.
     *
     * @param id the group key
     * @return the recorded group, or {@code null} if none is available
     */
    public JsonRegistryGroup getRegistryGroup(String id) {
        return registryGroups.get(id);
    }

    /**
     * Sets or replaces the creative-tab association for a group.
     *
     * @param groupId the group key
     * @param tab the creative-tab resource location
     */
    public void setRegistryGroupCreativeTab(String groupId, ResourceLocation tab) {
        registryGroupCreativeTabs.put(groupId, tab);
    }

    /**
     * Looks up the creative tab by its group key.
     *
     * @param groupId the group key
     * @return the associated tab ID, or {@code null} if none is available
     */
    public ResourceLocation getRegistryGroupCreativeTab(String groupId) {
        return registryGroupCreativeTabs.get(groupId);
    }

    // --- Reg ---

    /**
     * Records a handle under its content type and ID, replacing any previous handle for the pair.
     *
     * @param typeName the content type, such as {@code blocks}
     * @param id the definition ID within that type
     * @param reg the registration handle to record
     */
    public void putReg(String typeName, String id, Reg<?, ?> reg) {
        regStore.computeIfAbsent(typeName, k -> new LinkedHashMap<>()).put(id, reg);
    }

    /**
     * Looks up a handle by exact content type and ID.
     *
     * @param typeName the content type
     * @param id the definition ID within that type
     * @return the recorded handle, or {@code null} if none is available
     */
    public Reg<?, ?> getReg(String typeName, String id) {
        Map<String, Reg<?, ?>> map = regStore.get(typeName);
        return map != null ? map.get(id) : null;
    }

    /**
     * Looks up a block registration handle in the {@code blocks} content type.
     *
     * @param id the block definition ID
     * @return the typed block handle, or {@code null} if none is available
     */
    @SuppressWarnings("unchecked")
    public Reg<?, Block> getBlockReg(String id) {
        return (Reg<?, Block>) getReg("blocks", id);
    }
}
