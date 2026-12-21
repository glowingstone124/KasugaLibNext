package cn.kycraft.lattice.create.content.train.edge_point;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

class MultiTrackTargetingBehaviourTest {
    private record Target(UUID bindingId, String address, boolean owned)
            implements MultiTrackTargetingBehaviour.Target {}

    @Test
    void oldRemovalCannotReleaseReplacementAndDetachOnlyDeletesOwnedPoints() {
        var changes = new AtomicInteger();
        var targets = new MultiTrackTargetingBehaviour<Target>(changes::incrementAndGet);
        var removed = new ArrayList<Target>();
        var sign = BlockPos.ZERO;
        var existing = new Target(UUID.randomUUID(), "105", false);
        var cut = new Target(UUID.randomUUID(), "106", true);
        var replacement = new Target(UUID.randomUUID(), "105", false);
        assertTrue(targets.bind(sign, existing));
        assertTrue(targets.bind(sign, cut));
        assertFalse(targets.bind(sign.east(), replacement));
        assertFalse(targets.bind(sign, existing));
        assertFalse(targets.unbind(sign.east(), existing.bindingId(), removed::add));
        assertTrue(targets.unbind(sign, existing.bindingId(), removed::add));
        assertTrue(targets.bind(sign, replacement));
        assertFalse(targets.unbind(sign, existing.bindingId(), removed::add));
        assertEquals(List.of(cut, replacement), targets.targets(sign));
        assertEquals(sign, targets.owner("105"));
        targets.detach(sign, removed::add);
        assertEquals(List.of(cut), removed);
        assertTrue(targets.owners().isEmpty());
        assertNull(targets.owner("105"));
        assertNull(targets.owner("106"));
        assertEquals(6, changes.get());
    }
}
