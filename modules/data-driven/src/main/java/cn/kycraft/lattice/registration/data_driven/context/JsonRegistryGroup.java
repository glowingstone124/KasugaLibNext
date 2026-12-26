package cn.kycraft.lattice.registration.data_driven.context;

import cn.kycraft.lattice.registration.RegistryGroup;

/** Registry group created from a data-driven JSON registration session. */
public class JsonRegistryGroup extends RegistryGroup {
    private final String groupId;

    /**
     * Creates a JSON-backed registry group.
     *
     * @param groupId stable group id
     */
    public JsonRegistryGroup(String groupId) {
        this.groupId = groupId;
    }

    /**
     * Returns the stable id assigned to this group.
     *
     * @return group id
     */
    public String getGroupId() {
        return groupId;
    }
}
