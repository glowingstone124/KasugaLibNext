package cn.kycraft.lattice.rendering.models.mc.compat.voxy;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VoxyCompatTest {
    static class Renderer {
        Object system;

        public Object getVoxyRenderSystem() {
            return system;
        }
    }

    static class PortRenderer {
        public Object voxy$getRenderSystem() {
            return this;
        }
    }

    static class BrokenRenderer {
        public Object getVoxyRenderSystem() {
            throw new IllegalStateException("reloading");
        }
    }

    @Test
    void cachesTheGetterButRechecksTheCurrentSystem() {
        Renderer renderer = new Renderer();
        assertFalse(VoxyCompat.probeRenderer(renderer, true));
        renderer.system = new Object();
        assertTrue(VoxyCompat.probeRenderer(renderer, false));
        renderer.system = null;
        assertFalse(VoxyCompat.probeRenderer(renderer, false));
        assertTrue(VoxyCompat.probeRenderer(new PortRenderer(), false));
    }

    @Test
    void onlyReservesAPassForUnknownOrFailingPortsWhenRequested() {
        for (Object renderer : new Object[]{new Object(), new BrokenRenderer()}) {
            assertTrue(VoxyCompat.probeRenderer(renderer, true));
            assertFalse(VoxyCompat.probeRenderer(renderer, false));
        }
    }
}
