package cn.kycraft.lattice.create.content.train.drive;

import java.util.Objects;

/**
 * Independent traction and brake requests for a train cab. The three demands use the
 * closed interval from zero to one. A neutral reverser stores zero traction and retains both brakes.
 * @param reverser selected drive direction
 * @param traction normalized power request
 * @param brakeI normalized independent I brake channel
 * @param brakeD normalized independent D brake channel
 */
public record CabCommand(Reverser reverser, double traction, double brakeI, double brakeD) {
    /**
     * Direction applied to traction before passing a command to a signed backend.
     */
    public enum Reverser {
        /**
         * Use the traction request with a positive sign.
         */
        FORWARD,
        /**
         * Store zero traction, retaining the two brake requests.
         */
        NEUTRAL,
        /**
         * Use the magnitude with a negative sign when reading signed traction.
         */
        REVERSE
    }

    /**
     * Validates all three raw demands before applying the neutral direction.
     * @param reverser direction to store
     * @param traction power request in [0, 1]
     * @param brakeI I brake request in [0, 1]
     * @param brakeD D brake request in [0, 1]
     * @throws NullPointerException if the reverser is null
     * @throws IllegalArgumentException if any demand is nonfinite or outside the closed unit interval
     */
    public CabCommand {
        Objects.requireNonNull(reverser);
        if (!Double.isFinite(traction)
                || !Double.isFinite(brakeI)
                || !Double.isFinite(brakeD)
                || traction < 0
                || traction > 1
                || brakeI < 0
                || brakeI > 1
                || brakeD < 0
                || brakeD > 1) throw new IllegalArgumentException("Execution demand outside 0..1");
        if (reverser == Reverser.NEUTRAL) traction = 0;
    }

    /**
     * Converts a signed legacy notch into independent channels. A positive notch becomes a fraction
     * of the power range; a negative notch becomes a fraction of the brake range in channel D. Channel I starts at zero.
     * @param reverser direction for the resulting command
     * @param notch integer in the inclusive range from minus brakeNotches to powerNotches
     * @param powerNotches number of power steps, at least one
     * @param brakeNotches number of brake steps, at least one
     * @throws IllegalArgumentException if either range is empty or the notch lies outside it
     * @throws NullPointerException if the reverser is null and the notch configuration is valid
     */
    public CabCommand(Reverser reverser, int notch, int powerNotches, int brakeNotches) {
        this(
                reverser,
                power(notch, powerNotches, brakeNotches),
                0,
                braking(notch, powerNotches, brakeNotches));
    }

    private static double power(int notch, int power, int brake) {
        if (power < 1 || brake < 1 || notch > power || notch < -brake)
            throw new IllegalArgumentException("Notch range");
        return Math.max(0, notch) / (double) power;
    }

    private static double braking(int notch, int power, int brake) {
        power(notch, power, brake);
        return -Math.min(0, notch) / (double) brake;
    }

    /**
     * Combines the two brake demands for backends that accept a single input.
     * @return the larger of the I and D values
     */
    public double brake() {
        return Math.max(brakeI, brakeD);
    }

    /**
     * Applies the selected direction to the stored traction magnitude.
     * @return the negated stored magnitude for reverse, zero for neutral, or the stored magnitude for forward
     */
    public double signedTraction() {
        return reverser == Reverser.REVERSE ? -traction : traction;
    }
}
