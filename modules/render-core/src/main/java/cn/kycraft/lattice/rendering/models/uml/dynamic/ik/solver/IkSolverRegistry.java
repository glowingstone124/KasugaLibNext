package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver;

import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * 不可变求解器 provider 注册表。注册时快照 provider ID 与能力集合，之后 provider 修改自己的
 * capabilities 返回值不会改变已完成的绑定判断。
 */
public final class IkSolverRegistry {

    private final Map<String, Entry> entries;

    private IkSolverRegistry(Map<String, Entry> entries) {
        this.entries = Collections.unmodifiableMap(entries);
    }

    /**
     * 只注册明确支持的默认 provider（lattice:caliko 位置后端与 lattice:dls 单链耦合位姿）。
     *
     * @return 包含 Caliko 位置和 DLS 位姿求解器的注册表
     */
    public static IkSolverRegistry defaults() {
        return empty().with(new CalikoPositionSolverProvider()).with(new DlsSolverProvider());
    }

    /**
     * 空注册表；没有 provider 时 binder 会把所有算法判为 UNSUPPORTED。
     *
     * @return 未注册任何求解器的注册表
     */
    public static IkSolverRegistry empty() {
        return new IkSolverRegistry(new LinkedHashMap<>());
    }

    /**
     * 单位：无。返回追加 provider 后的新 registry；不修改本实例。重复 algorithm ID、null/空白 ID
     * 或 null provider 明确拒绝。
     *
     * @param provider 要追加的求解器提供方
     * @return 保留既有条目并加入此提供方的新注册表
     * @throws NullPointerException 若提供方为 {@code null}
     * @throws IllegalArgumentException 若 ID 为 null、空白或重复，或能力集合及其元素存在 null
     */
    public IkSolverRegistry with(IkSolverProvider provider) {
        Objects.requireNonNull(provider, "provider");
        String id = provider.id();
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("provider id must not be blank");
        }
        if (entries.containsKey(id)) {
            throw new IllegalArgumentException("duplicate solver provider id: " + id);
        }
        Set<IkCapability> capabilities = snapshot(provider.capabilities(), id);
        Map<String, Entry> copy = new LinkedHashMap<>(entries);
        copy.put(id, new Entry(provider, capabilities));
        return new IkSolverRegistry(copy);
    }

    /**
     * 按 algorithm ID 查找 provider。
     *
     * @param id 要查找的算法 ID
     * @return 匹配的提供方；ID 未注册或为 null 时返回空结果
     */
    public Optional<IkSolverProvider> find(String id) {
        Entry entry = id == null ? null : entries.get(id);
        return entry == null ? Optional.empty() : Optional.of(entry.provider());
    }

    /**
     * 单位：无。注册时快照的能力集合（不可变）；未知 ID 为空。binder 必须使用此快照，而不是
     * 重新调用 provider.capabilities()。
     *
     * @param id 要查找的算法 ID
     * @return 注册时的不可变能力集合；ID 未注册或为 null 时返回空结果
     */
    public Optional<Set<IkCapability>> capabilitiesOf(String id) {
        Entry entry = id == null ? null : entries.get(id);
        return entry == null ? Optional.empty() : Optional.of(entry.capabilities());
    }

    /**
     * 已注册 ID 的不可变快照集合。
     *
     * @return 当前注册的算法 ID 集合
     */
    public Set<String> ids() {
        return Set.copyOf(entries.keySet());
    }

    private static Set<IkCapability> snapshot(Set<IkCapability> capabilities, String id) {
        if (capabilities == null) {
            throw new IllegalArgumentException("provider '" + id + "' returned null capabilities");
        }
        EnumSet<IkCapability> copy = EnumSet.noneOf(IkCapability.class);
        for (IkCapability capability : capabilities) {
            if (capability == null) {
                throw new IllegalArgumentException("provider '" + id + "' returned a null capability");
            }
            copy.add(capability);
        }
        return Collections.unmodifiableSet(copy);
    }

    private record Entry(IkSolverProvider provider, Set<IkCapability> capabilities) {
    }
}
