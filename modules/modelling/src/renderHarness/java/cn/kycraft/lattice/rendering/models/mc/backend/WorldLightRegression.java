package cn.kycraft.lattice.rendering.models.mc.backend;

import cn.kycraft.lattice.rendering.lighting.LightBuffer;
import cn.kycraft.lattice.rendering.lighting.LightTiles;
import cn.kycraft.lattice.rendering.lighting.LightSource;
import cn.kycraft.lattice.rendering.models.uml.backend.gpu.buf.tbo.TBOBuffer;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

import static cn.kycraft.lattice.rendering.models.mc.backend.GlFixture.*;

/** Production resource shaders and buffer layout, tested with actual color/depth textures. */
final class WorldLightRegression {
    private static final int WIDTH = 192;
    private static final int HEIGHT = 128;
    private static final String LIGHTING = "/assets/lattice/shaders/core/lighting/";
    private static final String ROOT = LIGHTING + "world_lights";
    private static final int TILE = 32;
    private static final int ATLAS_WIDTH = TILE * 5;
    private static final int ATLAS_HEIGHT = TILE * 2;

    private static final LightSource POINT = LightSource.point(0, 0, 0).build();
    private static final LightSource PANEL = LightSource.area(0, 0, 0, .6f, .4f).twoSided(true).build();
    private static final LightSource VOLUME = LightSource.volumetric(0, 0, 0).medium(.5f, .25f).build();

    private WorldLightRegression() {}

    private record Scene(int program, int target, int depth, Matrix4f projection) {}

    private static Scene setup(GlFixture fixture, int vertices, int width, int height) throws Exception {
        int program = fixture.program(resource(ROOT + ".vsh"), resource(ROOT + ".fsh"));
        GL20.glUseProgram(program);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vertices);
        GL15.glBufferData(GL15.GL_ARRAY_BUFFER, new float[]{0, 0, 0, 2, 0, 0, 0, 2, 0}, GL15.GL_STATIC_DRAW);
        int position = GL20.glGetAttribLocation(program, "Position");
        GL20.glEnableVertexAttribArray(position);
        GL20.glVertexAttribPointer(position, 3, GL11.GL_FLOAT, false, 0, 0L);
        Matrix4f projection = new Matrix4f().perspective((float) Math.toRadians(60), (float) width / height, .1f, 100);
        GL20.glUniformMatrix4fv(GL20.glGetUniformLocation(program, "InverseViewProjection"), false,
                new Matrix4f(projection).invert().get(new float[16]));
        float[] color = new float[width * height * 4];
        Arrays.fill(color, .12f);
        for (int pixel = 0; pixel < width * height; pixel++) color[pixel * 4 + 3] = .75f;
        int scene = fixture.texture(GL30.GL_RGBA32F, GL11.GL_RGBA, width, height, color);
        int result = fixture.texture(GL30.GL_RGBA32F, GL11.GL_RGBA, width, height, null);
        int target = fixture.framebuffer(result, 0);
        int depth = depth(fixture, projection, 6, width, height);
        bindTexture(0, scene);
        integer(program, "SceneSampler", 0);
        integer(program, "DepthSampler", 1);
        integer(program, "LightSampler", 8);
        integer(program, "ShadowTileSize", TILE);
        integer(program, "ShadowPeeling", 1);
        integer(program, "AreaFilterSamples", 12);
        return new Scene(program, target, depth, projection);
    }

    static void run(Path output) throws Exception {
        int vertices = GL15.glGenBuffers();
        try (GlFixture fixture = new GlFixture();
             TBOBuffer lights = new TBOBuffer(() -> 8, LightBuffer.BYTES_PER_LIGHT * 64L, GL15.GL_DYNAMIC_DRAW)) {
            LightSource shaft = LightSource.spot(0, 0, -4).rotation(180, 0).cone(25, 45)
                    .baseRadius(1).range(8).intensity(24).medium(.6f, .2f).surfaceLighting(false).build();
            int terrain = terrainAtlas(fixture, vertices, shaft, -4);
            // Aim 220 blocks along a flat surface. The center sample lies half a pixel
            // off the optical axis of the 60-degree camera at a distance of 50 blocks.
            double offset = 50 * Math.tan(Math.toRadians(30)) / HEIGHT;
            double angle = Math.toRadians(1.1);
            LightSource grazing = LightSource.spot(offset - 220 * Math.cos(angle), offset, -50 + 220 * Math.sin(angle))
                    .rotation(91.1f, 0).cone(.01f, .02f).intensity(1_000_000).range(352).medium(0, 0).build();
            int ground = terrainAtlas(fixture, vertices, grazing, -50);
            Scene scene = setup(fixture, vertices, WIDTH, HEIGHT);
            int program = scene.program;
            int target = scene.target;
            int depth = scene.depth;
            Matrix4f projection = scene.projection;
            float[] baseline = draw(program, lights, target, depth);
            expect(center(baseline, 0), .12, 1e-5, "No-light scene color");
            expect(center(baseline, 3), .75, 1e-6, "Scene alpha");
            LightSource point = LightSource.point(0, 0, -4).temperature(2700).intensity(16).range(8).build();
            float[] warm = draw(program, lights, target, depth, point);
            require(center(warm, 0) > center(warm, 2) + .04, "Warm point light has no warm tint");
            require(center(warm, 0) > warm[(HEIGHT / 2 * WIDTH + 8) * 4], "Point falloff is missing");
            image(output.resolve("world-light-point-warm.png"), WIDTH, HEIGHT, warm);
            float[] cool = draw(program, lights, target, depth, point.toBuilder().temperature(12000).build());
            require(center(cool, 2) > center(cool, 0), "Cool point light has no cool tint");
            image(output.resolve("world-light-point-cool.png"), WIDTH, HEIGHT, cool);
            float[] stronger = draw(program, lights, target, depth, point.toBuilder().intensity(32).build());
            require(center(stronger, 0) > center(warm, 0), "Intensity has no effect");
            image(output.resolve("world-light-point-strong.png"), WIDTH, HEIGHT, stronger);
            identical(baseline, draw(program, lights, target, depth, point.toBuilder().intensity(0).build()), "Disabled light");
            identical(baseline, draw(program, lights, target, depth, point.toBuilder().range(1).build()), "Range cutoff");
            LightSource[] overlapping = new LightSource[32];
            Arrays.fill(overlapping, point);
            overlapping[0] = point.toBuilder().intensity(0).build();
            float[] generic = draw(program, lights, target, depth, overlapping);
            integer(program, "PointLightsOnly", 1);
            identical(generic, draw(program, lights, target, depth, overlapping), "Direct point-light path");
            identical(baseline, draw(program, lights, target, depth(fixture, projection, 100), overlapping),
                    "Points must not illuminate sky pixels");
            integer(program, "PointLightsOnly", 0);
            LightSource panel = LightSource.area(0, 0, -4, 3, 1).temperature(4500).intensity(12).range(8).build();
            identical(baseline, draw(program, lights, target, depth, panel), "Back of one-sided panel");
            float[] area = draw(program, lights, target, depth, panel.toBuilder().rotation(180, 0).build());
            require(center(area, 0) > .2, "Front of area light is dark");
            identical(area, draw(program, lights, target, depth, panel.toBuilder().twoSided(true).build()), "Two-sided panel");
            image(output.resolve("world-light-area.png"), WIDTH, HEIGHT, area);
            LightSource volume = LightSource.volumetric(0, 0, -4).range(2).intensity(60).temperature(7500).medium(.5f, .25f).build();
            float[] fog = draw(program, lights, target, depth, volume);
            require(center(fog, 2) > .16, "Volumetric scattering is missing");
            image(output.resolve("world-light-volume.png"), WIDTH, HEIGHT, fog);
            identical(baseline, draw(program, lights, target, depth(fixture, projection, 1), volume), "Foreground depth did not occlude volume");
            identical(baseline, draw(program, lights, target, depth, volume.toBuilder().position(0, 0, -10).build()), "Volume behind wall");
            float[] skyFog = draw(program, lights, target, depth(fixture, projection, 100), volume);
            require(center(skyFog, 2) > .16, "Sky rays lost volume");
            // A blocker between the old cone rim and the widened beam must still shadow the rim.
            // The spot faces the wall from z = -5.75 with a 45-degree outer slope and a 1-block
            // aperture, so the virtual apex sits one block behind the emitter and the wall
            // receiver behind screen pixel (114, 64) has apex-relative depth 1.25.
            LightSource beam = LightSource.spot(0, 0, -5.75).rotation(180, 0).cone(25, 45)
                    .baseRadius(1).intensity(20).range(8).medium(0, 0).build();
            bindTexture(2, blocker(fixture, 0));
            integer(program, "SolidShadow", 2);
            bindTexture(3, blocker(fixture, 0));
            integer(program, "FirstShadow", 3);
            bindTexture(4, blocker(fixture, 0));
            integer(program, "SecondShadow", 4);
            float[] unblocked = drawShadow(program, lights, target, 0, 0, depth, beam);
            require(pixel(unblocked, 114, 64) > pixel(baseline, 114, 64) + .01,
                    "Widened beam does not reach the outer rim");
            bindTexture(2, blocker(fixture, 1.1f));
            float[] blocked = drawShadow(program, lights, target, 0, 0, depth, beam);
            require(pixel(unblocked, 114, 64) - pixel(blocked, 114, 64) > .02,
                    "Outer-rim blocker is missing from the shadow atlas");
            expect(pixel(blocked, 114, 64), pixel(baseline, 114, 64), 1e-4, "Blocked rim still receives light");
            image(output.resolve("world-light-aperture.png"), WIDTH, HEIGHT, unblocked);
            image(output.resolve("world-light-aperture-shadow.png"), WIDTH, HEIGHT, blocked);
            // Exercise tiles beyond the old six-spot limit. Switching
            // the same shaft between an empty tile and the terrain tile must remove both
            // scattering and extinction, leaving the original scene color and alpha.
            bindTexture(2, terrain);
            float[] openShaft = drawShadow(program, lights, target, 8, 0, depth, shaft);
            require(center(openShaft, 0) > center(baseline, 0) + .05, "Adjacent shadow tile occluded the shaft");
            float[] closedShaft = drawShadow(program, lights, target, 9, 0, depth, shaft);
            expect(center(closedShaft, 0), center(baseline, 0), 1e-5, "Terrain did not stop volumetric light");
            expect(center(closedShaft, 3), .75, 1e-6, "Terrain changed scene alpha");
            // A few millimeters of reconstruction error at grazing incidence used to
            // extinguish the entire headlight footprint as the eye moved.
            int farDepth = depth(fixture, projection, 50.006f);
            bindTexture(2, ground);
            float[] free = draw(program, lights, target, farDepth, grazing);
            require(center(free, 0) > .13, "Grazing beam missed the receiver");
            float[] shadowed = drawShadow(program, lights, target, 9, 0, farDepth, grazing);
            expect(center(shadowed, 0), center(free, 0), .001, "Flat terrain shadowed its own footprint");
            float[] combined = draw(program, lights, target, depth, point, panel.toBuilder().rotation(180, 0).build(), volume);
            image(output.resolve("world-light-combined.png"), WIDTH, HEIGHT, combined);
            float[] reversed = draw(program, lights, target, depth, volume, panel.toBuilder().rotation(180, 0).build(), point);
            identical(combined, reversed, "Light insertion order changed output");
            identical(baseline, draw(program, lights, target, depth), "Light removal did not restore scene");
            LightSource smallVolume = volume.toBuilder().position(0, 0, -5.75).range(.45f).build();
            float[] single = draw(program, lights, target, depth, smallVolume);
            require(center(single, 2) > .13, "Single local volume did not illuminate the surface");
            identical(single, drawTiled(program, lights, target, depth, projection, smallVolume),
                    "A single tiled volume lost pixels");
            LightSource[] local = grid(16, .9f, POINT, PANEL, VOLUME);
            float[] reference = draw(program, lights, target, depth, local);
            require(!Arrays.equals(reference, baseline), "Local lights did not illuminate the test scene");
            float[] tiled = drawTiled(program, lights, target, depth, projection, local);
            identical(reference, tiled, "Tiled list omitted or reordered lighting");
            local = grid(16, .9f, POINT);
            local[3] = local[3].toBuilder().intensity(0).build();
            float[] points = draw(program, lights, target, depth, local);
            integer(program, "PointLightsOnly", 1);
            identical(points, drawTiled(program, lights, target, depth, projection, local),
                    "Tiled point lights differ from the direct reference");
            identical(baseline, drawTiled(program, lights, target, depth(fixture, projection, 100), projection, local),
                    "Tiled point lights must not illuminate the sky");
            integer(program, "PointLightsOnly", 0);
            LightSource strip = PANEL.toBuilder().size(2.4f, .2f).rotation(37, -15).build();
            LightSource[] strips = grid(16, .52f, strip);
            float[] panels = draw(program, lights, target, depth, strips);
            require(!Arrays.equals(panels, baseline), "Tilted panels did not light the surface");
            identical(panels, drawTiled(program, lights, target, depth, projection, strips),
                    "Tiled list clipped tilted panels");
            testSurfaceTexture(fixture, scene, lights);
            noError("world lights");
        } finally {
            GL15.glDeleteBuffers(vertices);
        }
    }

    private static LightSource[] grid(int count, float range, LightSource... pattern) {
        LightSource[] sources = new LightSource[count];
        for (int i = 0; i < count; i++) {
            double x = count == 1 ? 0 : (i % 4 - 1.5) * 2.4;
            double y = count == 1 ? 0 : (i / 4 % 4 - 1.5) * 1.5;
            double z = -5.75 + .05 * (i / 16);
            sources[i] = pattern[i % pattern.length].toBuilder().position(x, y, z).range(range).intensity(12).build();
        }
        return sources;
    }

    static Map<String, Object> benchmark(StandaloneRenderHarness.Options options) throws Exception {
        Map<String, LightSource[]> cases = new LinkedHashMap<>();
        cases.put("point-4", grid(4, .9f, POINT));
        cases.put("point-16", grid(16, .9f, POINT));
        cases.put("point-64", grid(64, 1.4f, POINT));
        cases.put("panel-4", grid(4, .9f, PANEL));
        cases.put("panel-16", grid(16, .9f, PANEL));
        cases.put("panel-strips", grid(16, .52f, PANEL.toBuilder().size(2.4f, .2f).build()));
        cases.put("panel-dense", grid(16, 8, PANEL));
        cases.put("volume-1", grid(1, .9f, VOLUME));
        cases.put("volume-16", grid(16, .9f, VOLUME));
        cases.put("mixed", grid(16, .9f, POINT, PANEL, VOLUME));

        Map<String, Object> results = new LinkedHashMap<>();
        int width = options.width();
        int height = options.height();
        int vertices = GL15.glGenBuffers();
        try (GlFixture fixture = new GlFixture();
             TBOBuffer lights = new TBOBuffer(() -> 8, 1L << 20, GL15.GL_DYNAMIC_DRAW)) {
            Scene scene = setup(fixture, vertices, width, height);
            for (Map.Entry<String, LightSource[]> entry : cases.entrySet()) {
                LightSource[] sources = entry.getValue();
                boolean pointsOnly = true;
                for (LightSource light : sources) {
                    if (light.type() != LightSource.Type.POINT) pointsOnly = false;
                }
                integer(scene.program, "PointLightsOnly", pointsOnly ? 1 : 0);
                int tileBytes = bindLights(scene.program, lights, scene.target, scene.depth, scene.projection,
                        width, height, sources);
                try {
                    double[] times = GlFixture.measureDraws(options.warmup(), options.frames());
                    Arrays.sort(times);
                    results.put(entry.getKey(), Map.of("gpuP50Ms", times[times.length / 2],
                            "gpuP95Ms", times[(int) Math.ceil(times.length * .95) - 1],
                            "frames", times.length, "warmup", options.warmup(), "lights", sources.length,
                            "tileBytes", tileBytes, "lastFrameSha256", frameHash(width, height)));
                } finally {
                    lights.unbind();
                }
            }
        } finally {
            GL15.glDeleteBuffers(vertices);
        }
        return Map.of("type", "world-lights", "width", width, "height", height, "scenarios", results,
                "measurement", "GL_TIME_ELAPSED for full-resolution lighting draws, excluding upload and readback");
    }

    private static int depth(GlFixture fixture, Matrix4f projection, float distance) {
        return depth(fixture, projection, distance, WIDTH, HEIGHT);
    }

    private static int depth(GlFixture fixture, Matrix4f projection, float distance, int width, int height) {
        float value = projection.transformProject(new Vector3f(0, 0, -distance)).z * .5f + .5f;
        float[] pixels = new float[width * height];
        Arrays.fill(pixels, value);
        return fixture.texture(GL30.GL_DEPTH_COMPONENT32F, GL11.GL_DEPTH_COMPONENT, width, height, pixels);
    }

    private static float[] draw(int program, TBOBuffer buffer, int target, int depth, LightSource... sources) {
        return drawTiled(program, buffer, target, depth, null, sources);
    }

    private static float[] drawTiled(int program, TBOBuffer buffer, int target, int depth,
                                     Matrix4f clip, LightSource... sources) {
        return drawWithShadow(program, buffer, target, depth, clip, -1, 0, sources);
    }

    private static float[] drawShadow(int program, TBOBuffer buffer, int target, int slot, float radius,
                                      int depth, LightSource source) {
        return drawWithShadow(program, buffer, target, depth, null, slot, radius, source);
    }

    private static float[] drawWithShadow(int program, TBOBuffer buffer, int target, int depth, Matrix4f clip,
                                         int slot, float radius, LightSource... sources) {
        int tileBytes = bindLights(program, buffer, target, depth, clip, WIDTH, HEIGHT, sources, slot, radius);
        try {
            if (clip != null) require(tileBytes > 0, "Sparse fixture did not activate light tiles");
            GlFixture.draw();
        } finally {
            buffer.unbind();
        }
        float[] pixels = read(WIDTH, HEIGHT, GL11.GL_RGBA, 4);
        for (float value : pixels) require(Float.isFinite(value), "Non-finite lighting output");
        return pixels;
    }

    private static int bindLights(int program, TBOBuffer buffer, int target, int depth, Matrix4f clip,
                                  int width, int height, LightSource[] sources) {
        return bindLights(program, buffer, target, depth, clip, width, height, sources, -1, 0);
    }

    private static int bindLights(int program, TBOBuffer buffer, int target, int depth, Matrix4f clip,
                                  int width, int height, LightSource[] sources, int slot, float radius) {
        int suffix = 0;
        ByteBuffer data = MemoryUtil.memAlloc((int) buffer.getSize());
        try {
            for (LightSource source : sources) LightBuffer.write(data, source, 0, 0, 0);
            if (slot >= 0) LightBuffer.setShadow(data, 0, slot, radius);
            if (clip != null) {
                LightTiles tiles = new LightTiles();
                suffix = tiles.prepare(data, sources.length, clip, width, height, data.capacity() / 16);
                if (suffix > 0) {
                    int start = data.position();
                    tiles.append(data, sources.length);
                    require(data.position() == start + suffix, "Invalid tile buffer size");
                }
            }
            data.flip();
            if (data.hasRemaining()) buffer.updateAll(data);
        } finally {
            MemoryUtil.memFree(data);
        }
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, target);
        GL11.glViewport(0, 0, width, height);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        GL11.glColorMask(true, true, true, true);
        bindTexture(1, depth);
        integer(program, "TileSize", suffix == 0 ? 0 : LightTiles.TILE_SIZE);
        integer(program, "LightCount", sources.length);
        buffer.bind(8);
        return suffix;
    }

    private static float center(float[] pixels, int channel) {
        return pixels[(HEIGHT / 2 * WIDTH + WIDTH / 2) * 4 + channel];
    }

    private static float pixel(float[] pixels, int x, int y) {
        return pixels[(y * WIDTH + x) * 4];
    }

    // Cover the widened rim but leave column 0 clear. Using the old pinhole projection
    // would clamp the receiver to that unshadowed column.
    private static int blocker(GlFixture fixture, float depth) {
        float[] pixels = new float[ATLAS_WIDTH * ATLAS_HEIGHT * 4];
        for (int y = 13; y <= 18; y++) {
            for (int x = 1; x <= 5; x++) pixels[(y * ATLAS_WIDTH + x) * 4] = depth;
        }
        return fixture.texture(GL30.GL_RGBA32F, GL11.GL_RGBA, ATLAS_WIDTH, ATLAS_HEIGHT, pixels);
    }

    /** Draw a flat surface into the tenth tile with the production caster shaders. */
    private static int terrainAtlas(GlFixture fixture, int vertices, LightSource light, float z) throws Exception {
        int program = fixture.program(resource(LIGHTING + "terrain_shadow.vsh"), resource(LIGHTING + "terrain_shadow.fsh"));
        GL20.glUseProgram(program);
        ByteBuffer data = MemoryUtil.memAlloc(LightBuffer.BYTES_PER_LIGHT);
        try {
            LightBuffer.write(data, light, 0, 0, 0);
            GL20.glUniformMatrix4fv(GL20.glGetUniformLocation(program, "ModelViewMat"), false,
                    LightBuffer.spotView(data, 0).get(new float[16]));
            GL20.glUniformMatrix4fv(GL20.glGetUniformLocation(program, "ProjMat"), false,
                    LightBuffer.spotProjection(data, 0).get(new float[16]));
        } finally {
            MemoryUtil.memFree(data);
        }
        int atlas = fixture.texture(GL30.GL_RGBA16F, GL11.GL_RGBA, ATLAS_WIDTH, ATLAS_HEIGHT,
                new float[ATLAS_WIDTH * ATLAS_HEIGHT * 4]);
        fixture.framebuffer(atlas, 0);
        GL11.glViewport(4 * TILE, TILE, TILE, TILE);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        GL11.glColorMask(true, true, true, true);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vertices);
        GL15.glBufferData(GL15.GL_ARRAY_BUFFER, new float[]{-32, -32, z, 32, -32, z, 0, 32, z}, GL15.GL_STATIC_DRAW);
        int position = GL20.glGetAttribLocation(program, "Position");
        GL20.glEnableVertexAttribArray(position);
        GL20.glVertexAttribPointer(position, 3, GL11.GL_FLOAT, false, 0, 0L);
        GlFixture.draw();
        float[] pixels = read(ATLAS_WIDTH, ATLAS_HEIGHT, GL11.GL_RED, 1);
        float hit = pixels[(TILE + TILE / 2) * ATLAS_WIDTH + 4 * TILE + TILE / 2];
        if (light.baseRadius() > 0) expect(hit, 1, .002, "Terrain depth from virtual apex");
        else expect(hit, 220, .4, "Grazing terrain depth");
        return atlas;
    }

    private static void testSurfaceTexture(GlFixture fixture, Scene scene, TBOBuffer lights) {
        // Sample either side of the optical axis so the light and angle are identical.
        // The two inner rows model light stone and dark grass in the shaded scene.
        float[] texture = {
                0, 0, 0, .75f, 1, 1, 1, .75f,
                .72f, .72f, .72f, .75f, .80f, .80f, .80f, .75f,
                .04f, .08f, .02f, .75f, .08f, .16f, .04f, .75f,
                .36f, .24f, .12f, .75f, .6f, .4f, .2f, .75f
        };
        bindTexture(0, fixture.texture(GL30.GL_RGBA32F, GL11.GL_RGBA, 2, 4, texture));
        LightSource headlight = LightSource.spot(0, 0, -4).rotation(180, 0).cone(45, 55)
                .range(352).intensity(1_000_000).medium(0, 0).build();
        LightSource point = LightSource.point(0, 0, -4).range(8).intensity(800).build();
        LightSource panel = LightSource.area(0, 0, -4, 2, 2).rotation(180, 0).range(8).intensity(300).build();
        LightSource volume = LightSource.volumetric(0, 0, -4).range(8).intensity(800).medium(0, 0).build();
        for (LightSource light : new LightSource[]{point, panel, volume, headlight}) {
            float[] pixels = draw(scene.program, lights, scene.target, scene.depth, light);
            checkSurfaceTexture(pixels, light.type().name());
        }
        float[] mixed = draw(scene.program, lights, scene.target, scene.depth, point, panel, headlight);
        checkSurfaceTexture(mixed, "Mixed lights");
        identical(mixed, draw(scene.program, lights, scene.target, scene.depth, headlight, panel, point),
                "Mixed lighting depends on source order");
        testScatteredLight(fixture, scene, lights, headlight.toBuilder().surfaceLighting(false).medium(.04f, -.8f).build());
        float[] off = draw(scene.program, lights, scene.target, scene.depth);
        expect(center(off, 1), .16, 1e-5, "Turning off the lights failed to restore the texture");
    }

    private static void checkSurfaceTexture(float[] pixels, String label) {
        int right = WIDTH / 2;
        int middle = HEIGHT / 2;
        float stone = pixel(pixels, right, middle - 1);
        require(stone > .82 && stone < 1, label + " failed to brighten stone without clipping: " + stone);
        require(stone - pixel(pixels, right - 1, middle - 1) > .02, label + " erased light stone detail");
        float green = center(pixels, 1);
        require(green < .95 && green > center(pixels, 0) + .1, label + " washed out the grass color");
        require(green > pixels[(middle * WIDTH + right - 1) * 4 + 1] + .08, label + " erased dark grass detail");
        int wood = (3 * HEIGHT / 4 * WIDTH + right) * 4;
        require(pixels[wood] > .6, label + " failed to brighten wood");
        expect(pixels[wood + 1] / pixels[wood], 2.0 / 3, .001, label + " changed the wood hue");
        expect(pixels[wood + 2] / pixels[wood], 1.0 / 3, .001, label + " changed the wood hue");
        expect(pixel(pixels, right - 1, HEIGHT / 4 - 1), 0, 1e-6, label + " added gray to black");
        expect(pixel(pixels, right, HEIGHT / 4 - 1), 1, 1e-5, label + " overexposed white");
        expect(center(pixels, 3), .75, 1e-6, label + " changed scene alpha");
    }

    private static void testScatteredLight(GlFixture fixture, Scene scene, TBOBuffer lights, LightSource shaft) {
        // Very bright but thin fog must not turn the stone into a solid white disc.
        float[] full = draw(scene.program, lights, scene.target, scene.depth, shaft);
        checkShaftTexture(full, "Full-resolution shaft");

        // The default path stores scattering and optical depth separately until the final pass.
        bindTexture(5, 0);
        int fog = fixture.texture(GL30.GL_RGBA16F, GL11.GL_RGBA, WIDTH / 2, HEIGHT / 2, null);
        integer(scene.program, "VolumeMode", 1);
        integer(scene.program, "VolumeSteps", 24);
        bindLights(scene.program, lights, fixture.framebuffer(fog, 0), scene.depth, null,
                WIDTH / 2, HEIGHT / 2, new LightSource[]{shaft});
        try {
            GlFixture.draw();
        } finally {
            lights.unbind();
        }
        float[] scattering = read(WIDTH / 2, HEIGHT / 2, GL11.GL_RED, 1);
        float peak = scattering[HEIGHT / 4 * (WIDTH / 2) + WIDTH / 4];
        require(Float.isFinite(peak) && peak > 1, "Invalid HDR scattering in half-resolution target: " + peak);
        bindTexture(5, fog);
        integer(scene.program, "VolumeSampler", 5);
        integer(scene.program, "VolumeMode", 2);
        float[] half = draw(scene.program, lights, scene.target, scene.depth, shaft);
        checkShaftTexture(half, "Half-resolution shaft");
        expect(center(half, 0), center(full, 0), .01, "Half-resolution fog changed the shaft's brightness");
        integer(scene.program, "VolumeMode", 0);
    }

    private static void checkShaftTexture(float[] pixels, String label) {
        int y = HEIGHT / 2 - 1;
        float stone = pixel(pixels, WIDTH / 2, y);
        require(stone > .8 && stone < 1, label + " missing or clipped");
        require(stone - pixel(pixels, WIDTH / 2 - 1, y) > .015, label + " erased stone detail");
        expect(center(pixels, 3), .75, 1e-6, label + " changed scene alpha");
    }

    private static void identical(float[] expected, float[] actual, String label) {
        for (int index = 0; index < expected.length; index++) expect(actual[index], expected[index], 1e-5, label);
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
