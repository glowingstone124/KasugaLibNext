package cn.kycraft.lattice.shader;

/**
 * A two-component GLSL vector expression in x, y order. Construct one with
 * {@link ShaderStageBuilder#vec2(FloatExpr, FloatExpr)}, use the {@link FragmentShaderBuilder#texCoord() texture coordinates}
 * of a fullscreen fragment stage, or pass a matching vec2 between custom stages.
 * The operations below record expressions for the shader to evaluate.
 */
public class Vec2Expr extends ShaderExpression {
    Vec2Expr(ShaderIr.Expression expression) {
        super(expression, ShaderType.VEC2);
    }

    /**
     * Adds corresponding components.
     *
     * @param right vector of addends
     * @return a vector expression containing the two sums
     * @throws NullPointerException if the expression operand is null
     */
    public Vec2Expr add(Vec2Expr right) { return new Vec2Expr(binary(type(), "+", this, right)); }

    /**
     * Subtracts each component of the right vector from this vector.
     *
     * @param right vector to subtract
     * @return a vector expression containing the two component differences
     * @throws NullPointerException if the expression operand is null
     */
    public Vec2Expr sub(Vec2Expr right) { return new Vec2Expr(binary(type(), "-", this, right)); }

    /**
     * Scales both components by the same shader value.
     *
     * @param right scalar factor
     * @return a vector expression containing the scaled components
     * @throws NullPointerException if the expression operand is null
     */
    public Vec2Expr mul(FloatExpr right) { return new Vec2Expr(binary(type(), "*", this, right)); }

    /**
     * Scales both components by a literal supplied from Java.
     *
     * @param right finite scalar factor to embed in the shader
     * @return a vector expression containing the scaled components
     * @throws IllegalArgumentException if the literal is NaN or infinite
     */
    public Vec2Expr mul(float right) { return mul(FloatExpr.literal(right)); }

    /**
     * Multiplies corresponding components.
     *
     * @param right vector of per-component factors
     * @return a vector expression containing the component products
     * @throws NullPointerException if the expression operand is null
     */
    public Vec2Expr mul(Vec2Expr right) { return new Vec2Expr(binary(type(), "*", this, right)); }

    /**
     * Divides both components by the same shader value.
     *
     * @param right scalar divisor; use a nonzero value for a defined quotient
     * @return a vector expression containing the component quotients
     * @throws NullPointerException if the expression operand is null
     */
    public Vec2Expr div(FloatExpr right) { return new Vec2Expr(binary(type(), "/", this, right)); }

    /**
     * Obtains the direction of a nonzero vector with GLSL {@code normalize}.
     *
     * @return a vector expression for the unit vector pointing in the same direction
     */
    public Vec2Expr normalize() { return new Vec2Expr(call(type(), "normalize", this)); }

    /**
     * Clamps x and y independently to their respective intervals.
     *
     * @param minimum lower bound for each component
     * @param maximum upper bounds, each at least its matching lower bound
     * @return a vector expression containing the two bounded values
     * @throws NullPointerException if either bound is null
     */
    public Vec2Expr clamp(Vec2Expr minimum, Vec2Expr maximum) {
        return new Vec2Expr(call(type(), "clamp", this, minimum, maximum));
    }

    /**
     * Takes the Euclidean length of the vector.
     *
     * @return a scalar shader expression for the square root of the sum of the two squared components
     */
    public FloatExpr length() { return new FloatExpr(call(ShaderType.FLOAT, "length", this)); }

    /**
     * Selects the first component.
     *
     * @return a scalar shader expression for the {@code .x} component
     */
    public FloatExpr x() { return component("x"); }

    /**
     * Selects the second component.
     *
     * @return a scalar shader expression for the {@code .y} component
     */
    public FloatExpr y() { return component("y"); }

    private FloatExpr component(String name) {
        return new FloatExpr(new ShaderIr.Swizzle(ShaderType.FLOAT, ir(), name));
    }
}
