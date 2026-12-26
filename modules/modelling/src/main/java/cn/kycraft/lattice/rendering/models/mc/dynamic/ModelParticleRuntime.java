package cn.kycraft.lattice.rendering.models.mc.dynamic;

import cn.kycraft.lattice.rendering.output.mc.CameraRenderContext;
import cn.kycraft.lattice.rendering.output.mc.CameraRenderFilter.PositionRule;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import cn.kycraft.lattice.rendering.effect.RenderPipelineRegistrar;
import cn.kycraft.lattice.rendering.effect.WorldRenderPipelineContext;
import cn.kycraft.lattice.rendering.effect.pipeline.*;
import cn.kycraft.lattice.rendering.models.mc.component.ModelComponents;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop.ModelTickLoop;
import cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop.PendingTransform;
import cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop.handler.ModelTickLoopModule;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/** Instance-owned simulation with a weak world-render registry. Never retains a model globally. */
public final class ModelParticleRuntime {
    /**
     * Identifier of the post-physics tick-loop module that owns model emitters.
     */
    public static final String MODULE_ID = "lattice:model_emitters";
    private static final double STEP = 1.0 / 120.0;
    private static final Map<EmitterModule, Boolean> MODULES = new WeakHashMap<>();
    private static final ResourceLocation DOT = ResourceLocation.parse("lattice:textures/particle/model_dot.png");
    private static final Map<ResourceLocation, ResourceLocation> TEXTURES = new java.util.concurrent.ConcurrentHashMap<>();
    private static boolean initialized;
    private static int lastVisibleCount;

    private ModelParticleRuntime() {}

    /**
     * Installs emitters once per instance and adds them to the world-render registry.
     * @param instance model that owns the simulation
     * @param components definition supplying emitter settings; an empty emitter list leaves the instance unchanged
     */
    public static void install(ModelInstance instance, ModelComponents components) {
        if (components.emitters().isEmpty() || module(instance) != null) return;
        EmitterModule module = new EmitterModule(components.emitters());
        instance.getTickLoop().addPostPhysics(MODULE_ID, module);
        synchronized (MODULES) { MODULES.put(module, Boolean.TRUE); }
    }

    /**
     * Looks up the emitter simulation attached to the model's tick loop.
     * @param instance model to inspect
     * @return attached simulation, or {@code null} if no emitter module is installed
     */
    public static EmitterModule module(ModelInstance instance) {
        return instance.getTickLoop().module(MODULE_ID, EmitterModule.class);
    }

    /**
     * Enables an installed emitter module for a live model.
     * @param instance model entering the Minecraft runtime
     */
    public static void register(ModelInstance instance) {
        EmitterModule module = module(instance);
        if (module != null && !instance.isClosed()) module.enable();
    }

    /**
     * Stops the installed emitter module and discards its particles and accumulated simulation time.
     * @param instance model leaving the Minecraft runtime
     */
    public static void unregister(ModelInstance instance) {
        EmitterModule module = module(instance);
        if (module != null) module.disable();
    }

    /** Old-world instances must be explicitly registered again before emitting in another world. */
    public static void clearWorldState() {
        for (EmitterModule module : modules()) module.resetWorld();
    }

    /**
     * Clears cached texture-availability decisions so subsequent rendering resolves them against current resources.
     */
    public static void invalidateTextures() { TEXTURES.clear(); }
    /**
     * Reports the number of particle billboards drawn by the most recent world-render invocation.
     * @return render-pass count after camera filtering and frustum culling
     */
    public static int lastVisibleCount() { return lastVisibleCount; }

    private static List<EmitterModule> modules() {
        synchronized (MODULES) { return new ArrayList<>(MODULES.keySet()); }
    }

    /**
     * Registers the translucent particle draw stage after vanilla particles on the first successful call.
     * @param registrar registrar for the client world-render pipeline
     */
    public static synchronized void initialize(RenderPipelineRegistrar registrar) {
        if (initialized) return;
        registrar.world(RenderPipelineDescriptor.builder(ResourceLocation.parse("lattice:effects/model_emitters"), RenderPhase.AFTER_PARTICLES)
                .draw(draw -> draw.vertexFormat(DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP)
                        .primitiveMode(VertexFormat.Mode.QUADS).bufferSize(32768).sortOnUpload(true)
                        .shaderState(RenderStateShard.POSITION_COLOR_TEX_LIGHTMAP_SHADER)
                        .blend(PipelineBlendMode.TRANSLUCENT).depthTest(PipelineDepthTest.LEQUAL)
                        .cull(PipelineCullMode.DISABLED).writeMask(PipelineWriteMask.COLOR).target(PipelineTarget.PARTICLES))
                .build(), ModelParticleRuntime::render);
        initialized = true;
    }

    /**
     * Snapshot of a particle for world rendering; vector values are copied on input and access.
     * @param position center in world coordinates, in blocks
     * @param size billboard side length in blocks
     * @param color RGBA vertex color
     * @param texture texture resource identifier before fallback resolution
     */
    public record ParticleView(Vector3d position, float size, Vector4f color, ResourceLocation texture) {
        /**
         * Creates a snapshot with independent position and color vectors.
         * @param position center in world coordinates, in blocks
         * @param size billboard side length in blocks
         * @param color RGBA vertex color
         * @param texture texture resource identifier
         */
        public ParticleView { position = new Vector3d(position); color = new Vector4f(color); }
        /**
         * Copies this snapshot's world-space center.
         * @return an independent vector in blocks
         */
        @Override public Vector3d position() { return new Vector3d(position); }
        /**
         * Copies this snapshot's RGBA vertex color.
         * @return an independent four-component color
         */
        @Override public Vector4f color() { return new Vector4f(color); }
    }

    /**
     * Owns one model's particle simulation, advanced after physics on its tick loop.
     */
    public static final class EmitterModule implements ModelTickLoopModule {
        private final List<EmitterState> emitters;
        private double accumulator;
        private boolean enabled, closed, autoActivationAllowed = true;

        private EmitterModule(List<ModelComponents.EmitterDefinition> definitions) {
            emitters = definitions.stream().map(EmitterState::new).toList();
        }
        /**
         * Returns whether the simulation is active and still open.
         * @return {@code true} when the module can advance on a tick
         */
        public boolean enabled() { return enabled && !closed; }
        /**
         * Reports whether the tick loop has destroyed the module.
         * @return {@code true} after destruction
         */
        public boolean closed() { return closed; }
        /**
         * Counts all currently simulated particles, before camera or frustum filtering.
         * @return number of live particles across the module's emitters
         */
        public int particleCount() { return emitters.stream().mapToInt(e -> e.particles.size()).sum(); }
        /**
         * Copies live particles into world-space rendering snapshots. Local-space particles follow their
         * emitter's last valid anchor transform; their size uses its largest absolute scale component.
         * @return unmodifiable list of snapshots from all emitters
         */
        public List<ParticleView> particles() {
            List<ParticleView> result = new ArrayList<>(particleCount());
            for (EmitterState emitter : emitters) for (Particle particle : emitter.particles) {
                Vector3d position = particle.position;
                float size = emitter.definition.sizePixels() / 16f;
                if (emitter.definition.localSpace()) {
                    Vector3f point = new Vector3f((float)position.x, (float)position.y, (float)position.z);
                    emitter.frame.apply(point);
                    position = new Vector3d(emitter.origin).add(point.x, point.y, point.z);
                    Vector3f scale = emitter.frame.transform().getScale(new Vector3f());
                    size *= Math.max(Math.abs(scale.x), Math.max(Math.abs(scale.y), Math.abs(scale.z)));
                }
                result.add(new ParticleView(position, size, emitter.definition.color(), emitter.texture));
            }
            return List.copyOf(result);
        }
        /**
         * Enables simulation and registration-based activation while the module remains open.
         */
        public void enable() { if (!closed) { enabled = true; autoActivationAllowed = true; } }
        /**
         * Stops simulation and automatic activation, and discards particles and accumulated time.
         */
        public void disable() { enabled = false; autoActivationAllowed = false; clear(); }
        private void resetWorld() { enabled = false; autoActivationAllowed = true; clear(); }
        private void clear() { accumulator = 0; for (EmitterState e : emitters) { e.particles.clear(); e.carry = 0; } }

        /**
         * Samples emitter anchors from the instance after physics. An enabled module advances in
         * 1/120-second steps, with at most 0.1 seconds of accumulated time per invocation.
         * Anchor sampling also runs with zero elapsed time, so local particles follow changes
         * to their anchor between simulation steps.
         * @param model shared model supplied by the tick loop
         * @param transforms pending poses supplied by the loop; anchor frames come from the instance skeleton
         * @param loop owner that supplies the instance, skeleton and world origin
         * @param deltaTime elapsed seconds; only finite positive values advance the simulation
         */
        @Override public void tick(Model model, PendingTransform[] transforms, ModelTickLoop loop, float deltaTime) {
            if (closed) return;
            ModelInstance instance = loop.getInstance();
            if (!enabled && autoActivationAllowed && MinecraftModelRuntime.isRegistered(instance)) enable();
            if (!enabled) return;
            var skeleton = instance.getSkeletonInstance();
            Vector3d origin = skeleton.getWorldOrigin();
            for (EmitterState emitter : emitters) {
                Transform frame = skeleton.anchorTransformRelative(emitter.definition.anchorName(), origin);
                emitter.valid = frame != null && frame.transform().isFinite();
                if (emitter.valid) { emitter.frame.set(frame); emitter.origin.set(origin); }
            }
            if (!(deltaTime > 0) || !Float.isFinite(deltaTime)) return;
            accumulator = Math.min(accumulator + deltaTime, 0.1);
            int steps = Math.min(12, (int)Math.floor((accumulator + 1e-8) / STEP));
            accumulator = Math.max(0, accumulator - steps * STEP);
            for (int i = 0; i < steps; i++) for (EmitterState emitter : emitters) emitter.step();
        }
        /**
         * Permanently closes this emitter module, clears its particles and emission state, and
         * removes it from the world render registry. Further ticks leave the module closed.
         * @param model shared model supplied when the owning tick loop is destroyed
         */
        @Override public void destroy(Model model) { closed = true; disable(); synchronized (MODULES) { MODULES.remove(this); } }
    }

    private static final class Particle {
        final Vector3d position;
        final Vector3d velocity;
        double age;
        Particle(Vector3d position, Vector3d velocity) { this.position = position; this.velocity = velocity; }
    }

    private static final class EmitterState {
        final ModelComponents.EmitterDefinition definition;
        final List<Particle> particles = new ArrayList<>();
        final Transform frame = new Transform();
        final Vector3d origin = new Vector3d();
        final Vector3d gravity;
        final ResourceLocation texture;
        double carry;
        boolean valid;
        EmitterState(ModelComponents.EmitterDefinition definition) {
            this.definition = definition;
            Vector3f acceleration = definition.gravityPixelsPerSecondSquared().div(16f);
            gravity = new Vector3d(acceleration.x, acceleration.y, acceleration.z);
            texture = textureLocation(definition.texture());
        }
        void step() {
            for (Iterator<Particle> it = particles.iterator(); it.hasNext();) {
                Particle p = it.next(); p.age += STEP;
                if (p.age + 1e-8 >= definition.lifetimeSeconds()) { it.remove(); continue; }
                p.velocity.fma(STEP, gravity); p.position.fma(STEP, p.velocity);
            }
            if (!valid || !definition.enabled()) return;
            carry += definition.rate() * STEP;
            int due = (int)Math.floor(carry + 1e-8);
            carry -= due; // discard emissions above budget, never defer a burst
            int count = Math.min(due, definition.maxParticles() - particles.size());
            for (int i = 0; i < count; i++) {
                double phi = ThreadLocalRandom.current().nextDouble() * Math.PI * 2;
                double cosine = 1 - ThreadLocalRandom.current().nextDouble() * (1 - Math.cos(Math.toRadians(definition.spreadDegrees())));
                double sine = Math.sqrt(Math.max(0, 1 - cosine * cosine));
                Vector3f direction = new Vector3f((float)(sine*Math.cos(phi)), (float)cosine, (float)(sine*Math.sin(phi)));
                Vector3d position;
                if (definition.localSpace()) position = new Vector3d();
                else {
                    frame.applyDirection(direction);
                    if (!direction.isFinite() || direction.lengthSquared() < 1e-12f) continue;
                    direction.normalize();
                    Vector3f point = frame.getPosition();
                    position = new Vector3d(origin).add(point.x, point.y, point.z);
                }
                particles.add(new Particle(position, new Vector3d(direction.x,direction.y,direction.z).mul(definition.speedPixelsPerSecond()/16.0)));
            }
        }
    }

    /**
     * Normalizes a texture identifier to a {@code textures/} path ending in {@code .png}.
     * @param value Minecraft resource identifier, or {@code null} or blank for the default particle dot
     * @return the normalized texture identifier
     */
    public static ResourceLocation textureLocation(String value) {
        if (value == null || value.isBlank()) return DOT;
        ResourceLocation id = ResourceLocation.parse(value);
        String path = id.getPath();
        if (!path.startsWith("textures/")) path = "textures/" + path;
        if (!path.endsWith(".png")) path += ".png";
        return ResourceLocation.fromNamespaceAndPath(id.getNamespace(), path);
    }

    private static void render(WorldRenderPipelineContext context) {
        List<ParticleView> particles = new ArrayList<>();
        for (EmitterModule module : modules()) if (module.enabled()) particles.addAll(module.particles());
        PositionRule filter = CameraRenderContext.currentFilter().particles();
        if (filter != PositionRule.ALL) {
            particles.removeIf(particle -> !filter.test(particle.position.x, particle.position.y, particle.position.z));
        }
        var camera = context.camera().getPosition();
        particles.sort(Comparator.comparingDouble((ParticleView p) -> p.position.distanceSquared(camera.x,camera.y,camera.z)).reversed());
        Set<RenderType> used = new HashSet<>();
        lastVisibleCount = 0;
        try {
            for (ParticleView p : particles) {
                double radius = p.size;
                if (context.frustum() != null && !context.frustum().isVisible(new net.minecraft.world.phys.AABB(
                        p.position.x-radius,p.position.y-radius,p.position.z-radius,p.position.x+radius,p.position.y+radius,p.position.z+radius))) continue;
                ResourceLocation texture = TEXTURES.computeIfAbsent(p.texture, id -> context.minecraft().getResourceManager().getResource(id).isPresent() ? id : DOT);
                RenderType type = context.pipeline().renderType(texture, false, false); used.add(type);
                VertexConsumer buffer = context.bufferSource().getBuffer(type);
                var pose = context.poseStack(); pose.pushPose();
                try {
                    pose.translate(p.position.x-camera.x,p.position.y-camera.y,p.position.z-camera.z);
                    pose.mulPose(context.camera().rotation());
                    Matrix4f matrix = pose.last().pose(); float half = p.size*0.5f;
                    vertex(buffer,matrix,-half,-half,0,1,p.color); vertex(buffer,matrix,half,-half,1,1,p.color);
                    vertex(buffer,matrix,half,half,1,0,p.color); vertex(buffer,matrix,-half,half,0,0,p.color);
                } finally { pose.popPose(); }
                lastVisibleCount++;
            }
        } finally { for (RenderType type : used) context.bufferSource().endBatch(type); }
    }
    private static void vertex(VertexConsumer buffer, Matrix4f pose, float x, float y, float u, float v, Vector4f color) {
        buffer.addVertex(pose,x,y,0).setColor(color.x,color.y,color.z,color.w).setUv(u,v).setLight(LightTexture.FULL_BRIGHT);
    }
}
