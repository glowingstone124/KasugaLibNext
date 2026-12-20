package cn.kycraft.lattice.registration.data_driven.context;

import cn.kycraft.lattice.registration.RegistryGroup;

/** A registration-tree group with the string ID assigned by the JSON build. */
public class JsonRegistryGroup extends RegistryGroup {
    private final String groupId;

    /**
     * Creates a group carrying the supplied ID.
     *
     * @param groupId the identifier to retain in the registration tree
     */
    public JsonRegistryGroup(String groupId) {
        this.groupId = groupId;
    }

    /**
     * @return the ID supplied at construction
     */
    public String getGroupId() {
        return groupId;
    }
}
