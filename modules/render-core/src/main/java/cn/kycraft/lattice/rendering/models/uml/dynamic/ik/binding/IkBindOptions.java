package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding;

/**
 * 绑定选项。{@code chainPrefix} 是唯一的显式命名空间：它只拼接在有效 chain/group ID 之前，
 * 不会修改不可变定义、target ID 或 role ID。默认空前缀；null 视为默认空串，保证构造后非空。
 *
 * <p>本类型构造后不可变，不含 Bone，也不持有 Skeleton。前缀不改变定义内的 ID 唯一性；
 * 拼接后的有效 ID 若与其它有效 ID 冲突，由 binder 作为绑定错误拒绝。</p>
 *
 * @param chainPrefix 原样拼在链 ID 前、用于校验闭合组有效 ID 的前缀；null 归一化为空串
 */
public record IkBindOptions(
        /** 单位：无。有效 chain/group ID 的前缀；默认空串，只影响绑定结果的命名空间。 */
        String chainPrefix) {

    /**
     * 保存原样拼接的前缀；分隔符由调用方包含在前缀中。
     *
     * @param chainPrefix 原样拼在链 ID 前、用于校验闭合组有效 ID 的前缀；null 归一化为空串
     */
    public IkBindOptions {
        chainPrefix = chainPrefix == null ? "" : chainPrefix;
    }

    /**
     * 单位：无。默认空前缀。
     *
     * @return 使用空前缀的绑定选项
     */
    public static IkBindOptions defaults() {
        return new IkBindOptions("");
    }
}
