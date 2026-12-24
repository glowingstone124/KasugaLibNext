package cn.kycraft.lattice.shader;

/**
 * A scalar GLSL {@code float} expression. Start with a value such as
 * {@link ShaderStageBuilder#uniformFloat(String, float)} or {@link ShaderStageBuilder#f32(float)}.
 * Arithmetic and comparisons build new expression nodes; using the result in a stage output
 * or assignment lets the shader evaluate it. For example, {@code x.add(1f).mul(y)} groups
 * the addition before the multiplication.
 *
 * <p>Overloads taking a Java {@code float} embed that finite value as a literal using
 * {@link Float#toString(float)}. Use expression operands to combine values read by the shader.
 */
public class FloatExpr extends ShaderExpression {
    FloatExpr(ShaderIr.Expression expression) {
        super(expression, ShaderType.FLOAT);
    }

    /**
     * Adds the right operand to this value.
     *
     * @param right shader value to add
     * @return a float expression for {@code this + right}
     * @throws NullPointerException if the expression operand is null
     */
    public FloatExpr add(FloatExpr right) { return new FloatExpr(binary(type(), "+", this, right)); }

    /**
     * Builds the shader sum with a literal right operand.
     *
     * @param right finite Java value to add
     * @return a float expression for {@code this + right}
     * @throws IllegalArgumentException if the literal is NaN or infinite
     */
    public FloatExpr add(float right) { return add(literal(right)); }

    /**
     * Subtracts the right operand from this value.
     *
     * @param right shader value to subtract
     * @return a float expression for {@code this - right}
     * @throws NullPointerException if the expression operand is null
     */
    public FloatExpr sub(FloatExpr right) { return new FloatExpr(binary(type(), "-", this, right)); }

    /**
     * Builds the shader difference with a literal right operand.
     *
     * @param right finite Java value to subtract
     * @return a float expression for {@code this - right}
     * @throws IllegalArgumentException if the literal is NaN or infinite
     */
    public FloatExpr sub(float right) { return sub(literal(right)); }

    /**
     * Multiplies this value by the right operand.
     *
     * @param right shader factor
     * @return a float expression for {@code this * right}
     * @throws NullPointerException if the expression operand is null
     */
    public FloatExpr mul(FloatExpr right) { return new FloatExpr(binary(type(), "*", this, right)); }

    /**
     * Builds the shader product with a literal right operand.
     *
     * @param right finite Java factor
     * @return a float expression for {@code this * right}
     * @throws IllegalArgumentException if the literal is NaN or infinite
     */
    public FloatExpr mul(float right) { return mul(literal(right)); }

    /**
     * Divides this value by the right operand. Use a nonzero divisor.
     *
     * @param right shader divisor
     * @return a float expression for {@code this / right}
     * @throws NullPointerException if the expression operand is null
     */
    public FloatExpr div(FloatExpr right) { return new FloatExpr(binary(type(), "/", this, right)); }

    /**
     * Divides this shader value by a literal.
     *
     * @param right finite Java divisor; use a nonzero value for a defined quotient
     * @return a float expression for {@code this / right}
     * @throws IllegalArgumentException if the literal is NaN or infinite
     */
    public FloatExpr div(float right) { return div(literal(right)); }

    /**
     * Changes the sign of this shader value.
     *
     * @return a float expression for unary {@code -this}
     */
    public FloatExpr negate() { return new FloatExpr(unary(type(), "-", this)); }

    /**
     * Takes the absolute value in the shader.
     *
     * @return a float expression for the magnitude of this value
     */
    public FloatExpr abs() { return function("abs"); }

    /**
     * Takes the sine of this angle in radians.
     *
     * @return a float expression for {@code sin(this)}
     */
    public FloatExpr sin() { return function("sin"); }

    /**
     * Takes the cosine of this angle in radians.
     *
     * @return a float expression for {@code cos(this)}
     */
    public FloatExpr cos() { return function("cos"); }

    /**
     * Raises the natural base e to this power in the shader.
     *
     * @return a float expression for the natural exponential
     */
    public FloatExpr exp() { return function("exp"); }

    /**
     * Takes the square root of a nonnegative shader value.
     *
     * @return a float expression for the square root
     */
    public FloatExpr sqrt() { return function("sqrt"); }

    /**
     * Emits {@code atan(this, x)}, the two-argument GLSL arctangent.
     *
     * @param x horizontal coordinate; the receiver is the vertical coordinate
     * @return a float expression for the angle in radians, with the quadrant determined by both coordinates
     * @throws NullPointerException if the expression operand is null
     */
    public FloatExpr atan2(FloatExpr x) { return function("atan", x); }

    /**
     * Emits {@code step(edge, this)}.
     *
     * @param edge threshold to compare against this value
     * @return a float expression evaluating to 0 below the edge and 1 at or above it
     * @throws NullPointerException if the expression operand is null
     */
    public FloatExpr step(FloatExpr edge) { return new FloatExpr(call(type(), "step", edge, this)); }

    /**
     * Selects the larger of two shader values.
     *
     * @param right other value to compare
     * @return a float expression for the larger value
     * @throws NullPointerException if the expression operand is null
     */
    public FloatExpr max(FloatExpr right) { return function("max", right); }

    /**
     * Selects the larger of this shader value and a literal.
     *
     * @param right finite Java value to compare
     * @return a float expression for the larger value
     * @throws IllegalArgumentException if the literal is NaN or infinite
     */
    public FloatExpr max(float right) { return max(literal(right)); }

    /**
     * Selects the smaller of two shader values.
     *
     * @param right other value to compare
     * @return a float expression for the smaller value
     * @throws NullPointerException if the expression operand is null
     */
    public FloatExpr min(FloatExpr right) { return function("min", right); }

    /**
     * Selects the smaller of this shader value and a literal.
     *
     * @param right finite Java value to compare
     * @return a float expression for the smaller value
     * @throws IllegalArgumentException if the literal is NaN or infinite
     */
    public FloatExpr min(float right) { return min(literal(right)); }

    /**
     * Clamps this value to the inclusive interval from minimum to maximum.
     *
     * @param minimum lower bound
     * @param maximum upper bound, greater than or equal to the lower bound
     * @return a float expression for the bounded value
     * @throws NullPointerException if either bound is null
     */
    public FloatExpr clamp(FloatExpr minimum, FloatExpr maximum) { return function("clamp", minimum, maximum); }

    /**
     * Uses this value as the input to the GLSL smooth Hermite transition.
     *
     * @param edge0 lower edge of the transition
     * @param edge1 upper edge, strictly greater than the lower edge
     * @return a float expression equal to 0 below the lower edge, 1 above the upper edge,
     *         and smoothly interpolated between them
     * @throws NullPointerException if either edge is null
     */
    public FloatExpr smoothstep(FloatExpr edge0, FloatExpr edge1) {
        return new FloatExpr(call(type(), "smoothstep", edge0, edge1, this));
    }

    /**
     * Linearly interpolates from this value to the other value.
     *
     * @param other second endpoint
     * @param amount weight of the second endpoint; weights outside [0, 1] extrapolate
     * @return a float expression for {@code mix(this, other, amount)}
     * @throws NullPointerException if either operand is null
     */
    public FloatExpr mix(FloatExpr other, FloatExpr amount) { return function("mix", other, amount); }

    /**
     * Tests whether this shader value is less than the right operand.
     *
     * @param right value to compare with this value
     * @return a shader condition for {@code this < right}
     * @throws NullPointerException if the expression operand is null
     */
    public BoolExpr lt(FloatExpr right) { return compare("<", right); }

    /**
     * Tests whether this shader value is less than or equal to the right operand.
     *
     * @param right value to compare with this value
     * @return a shader condition for {@code this <= right}
     * @throws NullPointerException if the expression operand is null
     */
    public BoolExpr lte(FloatExpr right) { return compare("<=", right); }

    /**
     * Tests whether this shader value is greater than the right operand.
     *
     * @param right value to compare with this value
     * @return a shader condition for {@code this > right}
     * @throws NullPointerException if the expression operand is null
     */
    public BoolExpr gt(FloatExpr right) { return compare(">", right); }

    /**
     * Tests whether this shader value is greater than or equal to the right operand.
     *
     * @param right value to compare with this value
     * @return a shader condition for {@code this >= right}
     * @throws NullPointerException if the expression operand is null
     */
    public BoolExpr gte(FloatExpr right) { return compare(">=", right); }

    /**
     * Compares the values evaluated by the shader, rather than Java object identity.
     *
     * @param right value to compare with this value
     * @return a shader condition for {@code this == right}
     * @throws NullPointerException if the expression operand is null
     */
    public BoolExpr equalTo(FloatExpr right) { return compare("==", right); }

    private FloatExpr function(String name, ShaderExpression... arguments) {
        ShaderExpression[] all = new ShaderExpression[arguments.length + 1];
        all[0] = this;
        System.arraycopy(arguments, 0, all, 1, arguments.length);
        return new FloatExpr(call(type(), name, all));
    }

    private BoolExpr compare(String operator, FloatExpr right) {
        return new BoolExpr(binary(ShaderType.BOOL, operator, this, right));
    }

    static FloatExpr literal(float value) {
        if (!Float.isFinite(value)) throw new IllegalArgumentException("Shader float literal must be finite");
        String source = Float.toString(value);
        if (!source.contains(".") && !source.contains("E") && !source.contains("e")) source += ".0";
        return new FloatExpr(new ShaderIr.Literal(ShaderType.FLOAT, source));
    }
}
