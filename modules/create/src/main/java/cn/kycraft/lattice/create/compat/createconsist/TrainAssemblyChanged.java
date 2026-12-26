package cn.kycraft.lattice.create.compat.createconsist;

import java.util.*;

/**
 * 一次编组变化：把「车厢 UUID 序列」翻译成索引映射与进出列表，设备据此重排自己的状态表。
 *
 * <p>纯数据 + 纯逻辑，不依赖 Minecraft，可单测。</p>
 *
 * @param trainId       列车 id
 * @param before        变化前的车厢 UUID 序列（顺序 = 旧 carriageIndex）
 * @param after         变化后的车厢 UUID 序列（顺序 = 新 carriageIndex）
 * @param oldToNewIndex 旧索引 → 新索引，{@code -1} 表示该车厢已离开本列车
 * @param newToOldIndex 新索引 → 旧索引，{@code -1} 表示新增车厢
 * @param movedOut      离开本列车的车厢
 * @param movedIn       新加入的车厢
 */
public record TrainAssemblyChanged(
        UUID trainId,
        List<UUID> before,
        List<UUID> after,
        int[] oldToNewIndex,
        int[] newToOldIndex,
        List<UUID> movedOut,
        List<UUID> movedIn
) {

    /**
     * 保存调用方已经算好的映射。四个列表复制为只读快照；两个索引数组分别复制。
     * 需要从车厢 UUID 计算映射时使用 {@link #of(UUID, List, List)}。
     *
     * @param trainId 此次变化所属列车的标识
     * @param before 变更前的车厢顺序；传入 {@code null} 视为空列表
     * @param after 变更后的车厢顺序；传入 {@code null} 视为空列表
     * @param oldToNewIndex 各旧索引对应的新索引，由调用方计算
     * @param newToOldIndex 各新索引对应的旧索引，由调用方计算
     * @param movedOut 离开的车厢；传入 {@code null} 视为空列表
     * @param movedIn 新加入的车厢；传入 {@code null} 视为空列表
     * @throws NullPointerException 任一数组为 {@code null} 或列表含 {@code null} 元素时
     */
    public TrainAssemblyChanged {
        before = before == null ? List.of() : List.copyOf(before);
        after = after == null ? List.of() : List.copyOf(after);
        oldToNewIndex = oldToNewIndex.clone();
        newToOldIndex = newToOldIndex.clone();
        movedOut = movedOut == null ? List.of() : List.copyOf(movedOut);
        movedIn = movedIn == null ? List.of() : List.copyOf(movedIn);
    }

    /**
     * 按旧顺序读取映射，更改返回数组不会改变这次编组记录。
     *
     * @return 从旧索引查新索引的数组副本；由工厂生成时，离开的车厢对应 {@code -1}
     */
    @Override
    public int[] oldToNewIndex() {
        return oldToNewIndex.clone();
    }

    /**
     * 按新顺序读取映射，更改返回数组不会改变这次编组记录。
     *
     * @return 从新索引查旧索引的数组副本；由工厂生成时，新加入的车厢对应 {@code -1}
     */
    @Override
    public int[] newToOldIndex() {
        return newToOldIndex.clone();
    }

    /**
     * 构造一次编组变化。
     *
     * <p>身份必须完整且唯一：有 {@code null}（车厢没有身份）或重复 UUID 时直接抛异常 —— 这类输入
     * 无法得到确定的映射，硬算只会把两节车厢的状态串到一起。调用方应当在构造之前就按「身份未知」
     * 放弃重映射（见 {@code TrainDeviceManager#remapConsistIfNeeded()}）。</p>
     *
     * @param trainId 要记录的列车标识
     * @param before 旧车厢顺序；{@code null} 视为空列表
     * @param after 新车厢顺序；{@code null} 视为空列表
     * @return 双向索引、按旧顺序列出的离开车厢，以及按新顺序列出的加入车厢
     * @throws IllegalArgumentException 某一侧含空标识或同一个 UUID 重复出现时
     */
    public static TrainAssemblyChanged of(UUID trainId, List<UUID> before, List<UUID> after) {
        List<UUID> safeBefore = before == null ? List.of() : before;
        List<UUID> safeAfter = after == null ? List.of() : after;
        requireCompleteIdentities("before", safeBefore);
        requireCompleteIdentities("after", safeAfter);

        Map<UUID, Integer> beforeIndex = new HashMap<>();
        for (int i = 0; i < safeBefore.size(); i++) {
            beforeIndex.putIfAbsent(safeBefore.get(i), i);
        }
        Map<UUID, Integer> afterIndex = new HashMap<>();
        for (int i = 0; i < safeAfter.size(); i++) {
            afterIndex.putIfAbsent(safeAfter.get(i), i);
        }

        // 一个目标索引只允许被认领一次（重复 UUID 已在入口处拒绝，这里的 claimed 只是防御性检查）。
        int[] oldToNew = new int[safeBefore.size()];
        Arrays.fill(oldToNew, -1);
        boolean[] claimedAfter = new boolean[safeAfter.size()];
        for (int i = 0; i < safeBefore.size(); i++) {
            Integer target = afterIndex.get(safeBefore.get(i));
            if (target != null && !claimedAfter[target]) {
                oldToNew[i] = target;
                claimedAfter[target] = true;
            }
        }

        int[] newToOld = new int[safeAfter.size()];
        Arrays.fill(newToOld, -1);
        boolean[] claimedBefore = new boolean[safeBefore.size()];
        for (int i = 0; i < safeAfter.size(); i++) {
            Integer source = beforeIndex.get(safeAfter.get(i));
            if (source != null && !claimedBefore[source]) {
                newToOld[i] = source;
                claimedBefore[source] = true;
            }
        }

        List<UUID> movedOut = new ArrayList<>();
        for (UUID id : safeBefore) {
            if (!afterIndex.containsKey(id)) {
                movedOut.add(id);
            }
        }
        List<UUID> movedIn = new ArrayList<>();
        for (UUID id : safeAfter) {
            if (!beforeIndex.containsKey(id)) {
                movedIn.add(id);
            }
        }
        return new TrainAssemblyChanged(trainId, safeBefore, safeAfter, oldToNew, newToOld, movedOut, movedIn);
    }

    /**
     * 比较变化前后的车厢顺序。
     * @return 车厢标识与顺序均一致时为 {@code true}，也包括两个空列表
     */
    public boolean isNoop() {
        return before.equals(after);
    }

    /**
     * 车厢身份必须完整：出现 {@code null}（车厢没有 id）或重复 UUID 时抛异常，
     * 不允许「猜一个映射」把状态串到别的车厢上。
     */
    private static void requireCompleteIdentities(String side, List<UUID> ids) {
        Set<UUID> seen = new HashSet<>();
        for (int i = 0; i < ids.size(); i++) {
            UUID id = ids.get(i);
            if (id == null) {
                throw new IllegalArgumentException(side + " 的第 " + i + " 节车厢没有身份（LatticeCarriageId 缺失），"
                        + "不能重映射");
            }
            if (!seen.add(id)) {
                throw new IllegalArgumentException(side + " 的第 " + i + " 节车厢身份重复（" + id + "），不能重映射");
            }
        }
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof TrainAssemblyChanged that)) {
            return false;
        }
        return Objects.equals(trainId, that.trainId)
                && before.equals(that.before)
                && after.equals(that.after)
                && Arrays.equals(oldToNewIndex, that.oldToNewIndex)
                && Arrays.equals(newToOldIndex, that.newToOldIndex);
    }

    @Override
    public int hashCode() {
        int result = Objects.hash(trainId, before, after);
        result = 31 * result + Arrays.hashCode(oldToNewIndex);
        result = 31 * result + Arrays.hashCode(newToOldIndex);
        return result;
    }

    @Override
    public String toString() {
        return "TrainAssemblyChanged{" + trainId + ", before=" + before.size() + " 节, after=" + after.size()
                + " 节, movedOut=" + movedOut.size() + ", movedIn=" + movedIn.size() + '}';
    }
}
