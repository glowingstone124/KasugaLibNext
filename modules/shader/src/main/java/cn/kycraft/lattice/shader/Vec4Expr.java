package cn.kycraft.lattice.shader;

/**
 * A four-component GLSL vector expression in x, y, z, w order. Use
 * {@link ShaderStageBuilder#vec4(Vec3Expr, FloatExpr)} to append a fourth component
 * to an existing vector, or construct it from four scalar expressions.
 * The same four components can be selected as r, g, b, a.
 *
 * <p>Use a vector in the role expected by the stage: {@link VertexShaderBuilder#position(Vec4Expr)}
 * records a clip-space position, and {@link FragmentShaderBuilder#fragmentColor(Vec4Expr)}
 * records an RGBA output.
 */
public class Vec4Expr extends ShaderExpression {
    Vec4Expr(ShaderIr.Expression expression) {
        super(expression, ShaderType.VEC4);
    }

    /**
     * Adds corresponding components of the two vectors.
     *
     * @param right vector of addends
     * @return a vector expression containing the component sums
     * @throws NullPointerException if the expression operand is null
     */
    public Vec4Expr add(Vec4Expr right) { return new Vec4Expr(binary(type(), "+", this, right)); }

    /**
     * Scales every component by the same shader value.
     *
     * @param right scalar factor
     * @return a vector expression containing the scaled components
     * @throws NullPointerException if the expression operand is null
     */
    public Vec4Expr mul(FloatExpr right) { return new Vec4Expr(binary(type(), "*", this, right)); }

    /**
     * Multiplies corresponding components of the two vectors.
     *
     * @param right vector of per-component factors
     * @return a vector expression containing the component products
     * @throws NullPointerException if the expression operand is null
     */
    public Vec4Expr mul(Vec4Expr right) { return new Vec4Expr(binary(type(), "*", this, right)); }

    /**
     * Selects the first component, also available as {@link #r()}.
     *
     * @return a scalar shader expression for the {@code .x} component
     */
    public FloatExpr x() { return component("x"); }

    /**
     * Selects the second component, also available as {@link #g()}.
     *
     * @return a scalar shader expression for the {@code .y} component
     */
    public FloatExpr y() { return component("y"); }

    /**
     * Selects the third component, also available as {@link #b()}.
     *
     * @return a scalar shader expression for the {@code .z} component
     */
    public FloatExpr z() { return component("z"); }

    /**
     * Selects the fourth component, also available as {@link #a()}.
     *
     * @return a scalar shader expression for the {@code .w} component
     */
    public FloatExpr w() { return component("w"); }

    /**
     * Selects the red component, the same lane as {@link #x()}.
     *
     * @return a scalar shader expression for the {@code .r} component
     */
    public FloatExpr r() { return component("r"); }

    /**
     * Selects the green component, the same lane as {@link #y()}.
     *
     * @return a scalar shader expression for the {@code .g} component
     */
    public FloatExpr g() { return component("g"); }

    /**
     * Selects the blue component, the same lane as {@link #z()}.
     *
     * @return a scalar shader expression for the {@code .b} component
     */
    public FloatExpr b() { return component("b"); }

    /**
     * Selects the alpha component, the same lane as {@link #w()}.
     *
     * @return a scalar shader expression for the {@code .a} component
     */
    public FloatExpr a() { return component("a"); }

    /**
     * Selects the first three components in red, green, blue order.
     *
     * @return a three-component shader expression containing x, y, and z
     */
    public Vec3Expr rgb() { return new Vec3Expr(new ShaderIr.Swizzle(ShaderType.VEC3, ir(), "rgb")); }

    private FloatExpr component(String name) {
        return new FloatExpr(new ShaderIr.Swizzle(ShaderType.FLOAT, ir(), name));
    }
}
