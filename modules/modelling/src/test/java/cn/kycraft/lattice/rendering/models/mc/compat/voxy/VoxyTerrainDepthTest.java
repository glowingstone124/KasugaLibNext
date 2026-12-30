package cn.kycraft.lattice.rendering.models.mc.compat.voxy;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.joml.Matrix4f;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VoxyTerrainDepthTest {
    static class Texture {
        public int id = 17;
    }

    static class Buffer {
        Texture texture = new Texture();

        public Texture getDepthTex() {
            return texture;
        }
    }

    record Properties(boolean isZero2One) {}

    static class Pipeline {
        public Buffer fb = new Buffer();
        public Properties properties = new Properties(false);
    }

    static class Viewport {
        public Matrix4f MVP = new Matrix4f().scaling(2, 4, 8);
    }

    static class Renderer {
        Viewport viewport = new Viewport();

        public Object voxy$getRenderSystem() {
            return this;
        }

        public Viewport getViewport() {
            return viewport;
        }
    }

    private final Pipeline pipeline = new Pipeline();
    private final Renderer renderer = new Renderer();

    @AfterEach
    void finishFrame() {
        VoxyTerrainDepth.endFrame(null);
    }

    @Test
    void repeatedExclusionAffectsOnlyTheRegisteredDimensionKey() {
        ResourceKey<Level> scene = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse("test:scene"));
        ResourceKey<Level> ground = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse("minecraft:overworld"));
        VoxyCompat.excludeTerrain(scene);
        VoxyCompat.excludeTerrain(scene);
        assertTrue(VoxyCompat.terrainExcluded(scene));
        assertFalse(VoxyCompat.terrainExcluded(ground));
    }

    @Test
    void borrowsTheCurrentTextureAndCopiesTheProjectionOnlyForTheRequestedView() {
        Viewport view = renderer.viewport;
        VoxyTerrainDepth.capture(pipeline, view);
        assertNull(VoxyTerrainDepth.forViewport(view));
        VoxyTerrainDepth.requestViewport(VoxyCompat.viewport(renderer));
        VoxyTerrainDepth.capture(pipeline, new Viewport());
        assertNull(VoxyTerrainDepth.forViewport(view));
        VoxyTerrainDepth.capture(pipeline, view);
        VoxyTerrainDepth depth = VoxyTerrainDepth.forViewport(view);
        assertNotNull(depth);
        assertEquals(17, depth.texture());
        assertFalse(depth.zeroToOne());
        assertEquals(4f, view.MVP.m11());
        view.MVP.identity();
        assertEquals(.25f, depth.inverseViewProjection().m11());
        pipeline.fb.texture.id = 31;
        pipeline.properties = new Properties(true);
        VoxyTerrainDepth.capture(pipeline, view);
        assertTrue(VoxyTerrainDepth.forViewport(view).zeroToOne());
        assertEquals(31, VoxyTerrainDepth.forViewport(view).texture());
        renderer.viewport = new Viewport();
        assertNull(VoxyTerrainDepth.forViewport(VoxyCompat.viewport(renderer)));
        VoxyTerrainDepth.capture(pipeline, renderer.viewport);
        assertNull(VoxyTerrainDepth.forViewport(view));
        VoxyTerrainDepth.requestViewport(view);
        VoxyTerrainDepth.capture(pipeline, view);
        finishFrame();
        assertNull(VoxyTerrainDepth.forViewport(view));
        VoxyTerrainDepth.capture(pipeline, view);
        assertNull(VoxyTerrainDepth.forViewport(view));
    }

    @Test
    void discardsStaleDataForMissingOrInvalidInputs() {
        assertNull(VoxyCompat.viewport(null));
        assertNull(VoxyCompat.viewport(new Object()));
        assertNull(VoxyCompat.viewport(new VoxyCompatTest.BrokenRenderer()));
        assertNull(VoxyCompat.viewport(new VoxyCompatTest.PortRenderer()));
        Viewport view = renderer.viewport;
        VoxyTerrainDepth.requestViewport(view);
        VoxyTerrainDepth.capture(pipeline, view);
        assertNotNull(VoxyTerrainDepth.forViewport(view));
        VoxyTerrainDepth.capture(new Object(), view);
        assertNull(VoxyTerrainDepth.forViewport(view));
        view.MVP.zero();
        VoxyTerrainDepth.capture(pipeline, view);
        assertNull(VoxyTerrainDepth.forViewport(view));
        view.MVP = null;
        VoxyTerrainDepth.capture(pipeline, view);
        assertNull(VoxyTerrainDepth.forViewport(view));
        view.MVP = new Matrix4f();
        pipeline.fb.texture.id = 0;
        VoxyTerrainDepth.capture(pipeline, view);
        assertNull(VoxyTerrainDepth.forViewport(view));
        pipeline.fb.texture = null;
        VoxyTerrainDepth.capture(pipeline, view);
        assertNull(VoxyTerrainDepth.forViewport(view));
        pipeline.fb = null;
        VoxyTerrainDepth.capture(pipeline, view);
        assertNull(VoxyTerrainDepth.forViewport(view));
    }
}
