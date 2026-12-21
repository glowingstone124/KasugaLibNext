package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkDiagnostic;

/**
 * 一次绑定尝试的结果。成功时携带不可变 rig 且不含 ERROR；失败时 rig 为空且至少有一条 ERROR。
 * diagnostics 防御复制且不可变，元素不允许为 null；成功值与 ERROR 不会同时存在。
 */
public record IkBindResult(
        /** 单位：无。成功时存在的绑定结果；失败时为空。 */
        Optional<BoundIkRig> rig,
        /** 单位：无。不可变诊断列表；失败结果至少含一条 ERROR。 */
        List<IkDiagnostic> diagnostics) {

    /**
     * 创建绑定结果并防御复制诊断。成功结果不能含 ERROR，失败结果至少需要一条 ERROR。
     *
     * @param rig 成功值，失败时传入空 Optional
     * @param diagnostics 诊断列表，不能为 null 或含 null 元素
     * @throws IllegalArgumentException 若实参为 null，或 rig 与诊断级别不一致
     */
    public IkBindResult {
        if (rig == null) {
            throw new IllegalArgumentException("rig optional must not be null");
        }
        if (diagnostics == null) {
            throw new IllegalArgumentException("diagnostics must not be null");
        }
        List<IkDiagnostic> copy = new ArrayList<>(diagnostics.size());
        boolean hasError = false;
        for (IkDiagnostic diagnostic : diagnostics) {
            if (diagnostic == null) {
                throw new IllegalArgumentException("diagnostics must not contain null elements");
            }
            if (diagnostic.severity() == IkDiagnostic.Severity.ERROR) {
                hasError = true;
            }
            copy.add(diagnostic);
        }
        diagnostics = List.copyOf(copy);
        if (rig.isPresent() && hasError) {
            throw new IllegalArgumentException("a successful result must not carry ERROR diagnostics");
        }
        if (rig.isEmpty() && !hasError) {
            throw new IllegalArgumentException("a failed result must carry an ERROR diagnostic");
        }
    }

    /**
     * 创建包含绑定骨架且诊断列表为空的成功结果。
     *
     * @param rig 已绑定的骨架
     * @return 成功结果
     * @throws IllegalArgumentException 若 {@code rig} 为 null
     */
    public static IkBindResult success(BoundIkRig rig) {
        if (rig == null) {
            throw new IllegalArgumentException("successful rig must not be null");
        }
        return new IkBindResult(Optional.of(rig), List.of());
    }

    /**
     * 创建包含一条错误诊断的失败结果。
     *
     * @param diagnostic 严重度为 {@code ERROR} 的诊断
     * @return 未绑定骨架的失败结果
     * @throws IllegalArgumentException 若诊断为 null 或严重度不是 {@code ERROR}
     */
    public static IkBindResult failure(IkDiagnostic diagnostic) {
        if (diagnostic == null) {
            throw new IllegalArgumentException("failure diagnostic must not be null");
        }
        return new IkBindResult(Optional.empty(), List.of(diagnostic));
    }

    /**
     * 检查是否存在可用的绑定结果。
     *
     * @return 存在绑定骨架时为 {@code true}
     */
    public boolean isSuccess() {
        return rig.isPresent();
    }
}
