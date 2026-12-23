package cn.kycraft.lattice.create.content.train.circuit;

import static cn.kycraft.lattice.create.content.train.circuit.CircuitLines.*;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class CircuitLinesTest {
    @Test
    void inspectionIncludesOpenContactsAndThirdPartyProviders() {
        var lines = new CircuitLines();
        assertTrue(lines.contacts().contains(PIPE_TARGET));
        assertEquals(0, lines.providerCount(PIPE_TARGET));
        var key = new Line("extension");
        var owner = new Source(java.util.UUID.randomUUID(), "module");
        var p = lines.provide(key, owner, () -> .75);
        assertTrue(lines.contacts().contains(key));
        assertEquals(owner, lines.sources(key).getFirst());
        assertEquals(1, lines.providerCount(key));
        p.close();
        assertFalse(lines.contacts().contains(key));
    }

    @Test
    void contactsAreLocalAndReadTheirCurrentLevel() {
        var a = new CircuitLines();
        var b = new CircuitLines();
        var handle = new double[] {.25};
        var cab = a.provide(TRAIN_BRAKE, () -> handle[0]);
        var monitor = a.provide(TRAIN_BRAKE, () -> .6);
        assertEquals(.6, a.read(TRAIN_BRAKE));
        handle[0] = .9;
        assertEquals(.9, a.read(TRAIN_BRAKE));
        assertFalse(b.driven(TRAIN_BRAKE));
        assertEquals(0, b.read(TRAIN_BRAKE));
        cab.close();
        assertEquals(.6, a.read(TRAIN_BRAKE));
        monitor.close();
        var replacement = a.provide(TRAIN_BRAKE, () -> .2);
        monitor.close();
        assertEquals(.2, a.read(TRAIN_BRAKE));
        replacement.close();
        assertFalse(a.driven(TRAIN_BRAKE));
    }

    @Test
    void isolatedMachineIsDistinctFromAnAbsentMachine() {
        var lines = new CircuitLines();
        assertFalse(lines.driven(DISTRIBUTOR));
        var valve = lines.provide(DISTRIBUTOR, () -> 0);
        assertTrue(lines.driven(DISTRIBUTOR));
        assertEquals(0, lines.count(DISTRIBUTOR));
        lines.provide(COMPRESSOR, () -> 1);
        lines.provide(COMPRESSOR, () -> 1);
        assertEquals(2, lines.count(COMPRESSOR));
        lines.provide(COMPRESSOR_ENABLE, () -> 1);
        var cutout = lines.provide(COMPRESSOR_ENABLE, () -> 0);
        assertEquals(0, lines.read(COMPRESSOR_ENABLE));
        cutout.close();
        assertEquals(1, lines.read(COMPRESSOR_ENABLE));
        assertEquals(500, lines.read(PIPE_TARGET));
        lines.provide(PIPE_TARGET, () -> 600);
        assertEquals(600, lines.read(PIPE_TARGET));
        valve.close();
        assertFalse(lines.driven(DISTRIBUTOR));
    }
}
