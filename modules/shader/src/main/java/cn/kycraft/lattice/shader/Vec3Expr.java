package cn.kycraft.lattice.shader;

/**
 * A three-component GLSL vector expression. Construct it in x, y, z order with
 * {@link ShaderStageBuilder#vec3(FloatExpr, FloatExpr, FloatExpr)} or read a declared
 * vector such as a {@link ShaderStageBuilder#inputVec3(String) stage input}.
 * Operations build new expressions; a stage evaluates them when it uses the result,
 * for example in a {@link VertexShaderBuilder#outputVec3(String, Vec3Expr) vertex output}.
 */
public class Vec3Expr extends ShaderExpression {
    Vec3Expr(ShaderIr.Expression expression) {
        super(expression, ShaderType.VEC3);
    }

    /**
     * Adds corresponding components of the two vectors.
     *
     * @param right vector of addends
     * @return a vector expression containing the component sums
     * @throws NullPointerException if the expression operand is null
     */
    public Vec3Expr add(Vec3Expr right) { return new Vec3Expr(binary(type(), "+", this, right)); }

    /**
     * Subtracts each component of the right vector from the corresponding component of this vector.
     *
     * @param right vector to subtract
     * @return a vector expression containing the component differences
     * @throws NullPointerException if the expression operand is null
     */
    public Vec3Expr sub(Vec3Expr right) { return new Vec3Expr(binary(type(), "-", this, right)); }

    /**
     * Scales every component by the same shader value.
     *
     * @param right scalar factor
     * @return a vector expression containing the scaled components
     * @throws NullPointerException if the expression operand is null
     */
    public Vec3Expr mul(FloatExpr right) { return new Vec3Expr(binary(type(), "*", this, right)); }

    /**
     * Scales every component by a literal supplied from Java.
     *
     * @param right finite scalar factor to embed in the shader
     * @return a vector expression containing the scaled components
     * @throws IllegalArgumentException if the literal is NaN or infinite
     */
    public Vec3Expr mul(float right) { return mul(FloatExpr.literal(right)); }

    /**
     * Multiplies corresponding components of the two vectors.
     *
     * @param right vector of per-component factors
     * @return a vector expression containing the component products
     * @throws NullPointerException if the expression operand is null
     */
    public Vec3Expr mul(Vec3Expr right) { return new Vec3Expr(binary(type(), "*", this, right)); }

    /**
     * Divides every component by the same shader value.
     *
     * @param right scalar divisor; use a nonzero value for a defined quotient
     * @return a vector expression containing the three quotients
     * @throws NullPointerException if the expression operand is null
     */
    public Vec3Expr div(FloatExpr right) { return new Vec3Expr(binary(type(), "/", this, right)); }

    /**
     * Divides each component of this vector by the matching component of the right vector.
     *
     * @param right component divisors; use nonzero components for defined quotients
     * @return a vector expression containing the component quotients
     * @throws NullPointerException if the expression operand is null
     */
    public Vec3Expr div(Vec3Expr right) { return new Vec3Expr(binary(type(), "/", this, right)); }

    /**
     * Uses GLSL {@code normalize} to obtain the direction of a nonzero vector.
     *
     * @return a vector expression for the unit vector pointing in the same direction
     */
    public Vec3Expr normalize() { return new Vec3Expr(call(type(), "normalize", this)); }

    /**
     * Selects the larger value independently for each pair of components.
     *
     * @param right vector of values to compare
     * @return a vector expression containing the component maxima
     * @throws NullPointerException if the expression operand is null
     */
    public Vec3Expr max(Vec3Expr right) { return new Vec3Expr(call(type(), "max", this, right)); }

    /**
     * Takes the scalar product with the right vector.
     *
     * @param right other vector in the product
     * @return a scalar shader expression for the sum of the three component products
     * @throws NullPointerException if the expression operand is null
     */
    public FloatExpr dot(Vec3Expr right) { return new FloatExpr(call(ShaderType.FLOAT, "dot", this, right)); }

    /**
     * Takes the Euclidean length of this three-component vector.
     *
     * @return a scalar shader expression for the square root of the sum of squared components
     */
    public FloatExpr length() { return new FloatExpr(call(ShaderType.FLOAT, "length", this)); }

    /**
     * Selects the first component of this vector.
     *
     * @return a scalar shader expression for the {@code .x} component
     */
    public FloatExpr x() { return component("x"); }

    /**
     * Selects the second component of this vector.
     *
     * @return a scalar shader expression for the {@code .y} component
     */
    public FloatExpr y() { return component("y"); }

    /**
     * Selects the third component of this vector.
     *
     * @return a scalar shader expression for the {@code .z} component
     */
    public FloatExpr z() { return component("z"); }

    private FloatExpr component(String name) {
        return new FloatExpr(new ShaderIr.Swizzle(ShaderType.FLOAT, ir(), name));
    }
}
