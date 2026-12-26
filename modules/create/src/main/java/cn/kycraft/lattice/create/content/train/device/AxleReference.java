package cn.kycraft.lattice.create.content.train.device;

import java.util.UUID;

/**
 * Identifies one reported axle passage by carriage, reference roles, travel direction and tick.
 * The two role flags describe the same axle independently; both may be true for a single reference axle.
 *
 * @param carriageId carriage identity supplied by the passage source
 * @param forwardReference whether this is the reference axle for forward travel
 * @param reverseReference whether this is the reference axle for reverse travel
 * @param direction sign of observed travel: {@code 1} for forward or {@code -1} for reverse
 * @param tick tick recorded by the reporting source
 */
public record AxleReference(
        UUID carriageId,
        boolean forwardReference,
        boolean reverseReference,
        int direction,
        long tick) {
    /**
     * Retains the passage data after validating its direction.
     *
     * @param carriageId supplied carriage identifier
     * @param forwardReference forward-reference flag
     * @param reverseReference reverse-reference flag
     * @param direction signed travel direction, either positive one or negative one
     * @param tick source tick, retained as supplied
     * @throws IllegalArgumentException if the direction is neither {@code 1} nor {@code -1}
     */
    public AxleReference {
        if (direction != 1 && direction != -1) throw new IllegalArgumentException("direction");
    }
}
