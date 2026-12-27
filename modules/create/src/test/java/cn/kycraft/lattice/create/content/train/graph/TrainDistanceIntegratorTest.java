package cn.kycraft.lattice.create.content.train.graph;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class TrainDistanceIntegratorTest {
    @Test
    void readAdvancesOnlyTheCallingObserversBaseline() {
        var distance = new TrainDistanceIntegrator();
        var first = new Object();
        var second = new Object();
        distance.addDistance(12);
        assertEquals(0, distance.getAndResetDistance(first));
        distance.addDistance(3);
        assertEquals(0, distance.getAndResetDistance(second));
        distance.addDistance(4);
        assertEquals(7, distance.getDistance(first));
        assertEquals(7, distance.getAndResetDistance(first));
        assertEquals(0, distance.getAndResetDistance(first));
        assertEquals(4, distance.getAndResetDistance(second));
        distance.addDistance(-2);
        assertEquals(-2, distance.getAndResetDistance(first));
        distance.resetDistance(second);
        assertEquals(0, distance.getAndResetDistance(second));
        distance.resetDistance();
        assertEquals(0, distance.getAndResetDistance(first));
    }
}
