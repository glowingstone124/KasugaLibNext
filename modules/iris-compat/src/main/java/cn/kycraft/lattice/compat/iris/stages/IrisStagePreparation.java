package cn.kycraft.lattice.compat.iris.stages;

import cn.kycraft.lattice.rendering.output.mc.iris.CameraIrisSession;
import com.mojang.blaze3d.shaders.Program;
import com.mojang.logging.LogUtils;
import com.mojang.blaze3d.systems.RenderSystem;
import net.irisshaders.iris.Iris;
import net.irisshaders.iris.pipeline.IrisRenderingPipeline;
import net.irisshaders.iris.pipeline.programs.ShaderKey;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.lwjgl.opengl.GL20C.*;

/**
 * Opt in to preparing fresh vertex/fragment stages for one anticipated level change.
 * Never delays deletion of a pack object, borrows a compiled shader or reuses a linked program.
 * Confined to the main render thread and context.
 */
public final class IrisStagePreparation {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int LIMIT = 192;
    private static final int MAX_SOURCE = 1024 * 1024;
    private static final int BUDGET = 16 * MAX_SOURCE;
    private static final long MAX_AGE = 30_000_000_000L;

    private static IrisStagePreparation pending;
    private static IrisStagePreparation replacing;
    private static IrisStagePreparation retiring;
    private static IrisStagePreparation constructing;
    private static Claim request;
    private static int nested;

    /** Markers applied by the matched set of lifecycle hooks. */
    public interface FrameHook {}
    /** Marks pipelines with matched replacement and destruction callbacks. */
    public interface PipelineHook {}

    /** Provides identity checks on the GL shader owned by a program wrapper. */
    public interface NativeStage {
        /** Returns the wrapper's current GL name, or its closed sentinel. */
        int lattice$stageId();
        /**
         * Detaches the name only if it still matches the expected value. On success the caller owns
         * deletion.
         */
        boolean lattice$detachStage(int expected);
    }

    private record Key(Program.Type type, String name) {
        int target() { return type == Program.Type.VERTEX ? GL_VERTEX_SHADER : GL_FRAGMENT_SHADER; }
    }
    private record Candidate(Key key, Program program) {}
    private record Stage(int id, ByteBuffer source) {}
    private record Receipt(Key key, Program wrapper, Stage stage) {}

    private final IrisRenderingPipeline owner;
    private final long window = GLFW.glfwGetCurrentContext();
    private final GLCapabilities gl = GL.getCapabilities();
    private final long start = System.nanoTime();
    private final List<Candidate> candidates = new ArrayList<>();
    private final Map<Program, Boolean> seen = new IdentityHashMap<>();
    private final Map<Key, Stage> privateStages = new HashMap<>();
    private final List<Receipt> adopted = new ArrayList<>();
    private final int[] length = new int[1];
    private int cursor;
    private int available = BUDGET;
    private ByteBuffer scratch;
    private boolean destroyed;
    private boolean tried;
    private long total, worst;
    private int copied;
    private boolean completed;
    private int rolledBack;

    private IrisStagePreparation(IrisRenderingPipeline pipeline) {
        owner = pipeline;
        for (ShaderKey key : ShaderKey.values()) {
            ShaderInstance shader = pipeline.getShaderMap().getShader(key);
            if (shader == null) continue;
            add(Program.Type.VERTEX, shader.getVertexProgram());
            add(Program.Type.FRAGMENT, shader.getFragmentProgram());
        }
    }

    private void add(Program.Type type, Program program) {
        if (program instanceof NativeStage && candidates.size() < LIMIT
                && seen.put(program, Boolean.TRUE) == null) {
            candidates.add(new Candidate(new Key(type, program.getName()), program));
        }
    }

    private static boolean main() {
        return RenderSystem.isOnRenderThread() && CameraIrisSession.current() == null;
    }

    private boolean here() {
        return window == GLFW.glfwGetCurrentContext() && gl == GL.getCapabilities();
    }

    private boolean valid() {
        return System.nanoTime() - start <= MAX_AGE && Iris.getPipelineManager() != null
                && owner == Iris.getPipelineManager().getPipelineNullable();
    }

    /**
     * Discards a pending plan on the main render thread, deferring GL cleanup until its context is
     * current.
     */
    public static void cancel() {
        if (pending != null && main()) pending.release();
    }

    /**
     * On the main render thread, schedule preparation for the active Iris pipeline if its lifecycle
     * hooks are present. Repeated requests for a valid plan are coalesced.
     */
    public static void prepare() {
        if (!NativeStage.class.isAssignableFrom(Program.class)
                || !FrameHook.class.isInstance(Minecraft.getInstance())) return;
        if (!main() || replacing != null || retiring != null || Iris.getPipelineManager() == null) return;
        if (pending != null) {
            if (pending.valid() || !pending.here()) return;
            pending.release();
        }
        long window = GLFW.glfwGetCurrentContext();
        if (window == 0 || window != Minecraft.getInstance().getWindow().getWindow()) return;
        if (Iris.getPipelineManager().getPipelineNullable() instanceof IrisRenderingPipeline pipeline
                && PipelineHook.class.isInstance(pipeline)) {
            pending = new IrisStagePreparation(pipeline);
            LOGGER.debug("Preparing up to {} Iris stages for a level change", pending.candidates.size());
        }
    }

    static boolean owns(Program vertex, int id) {
        if (constructing == null) return false;
        for (Receipt receipt : constructing.adopted) {
            if (receipt.wrapper == vertex && receipt.stage.id == id) return true;
        }
        return false;
    }

    /**
     * Drains retired allocations and prepares at most one candidate stage on the owning render context.
     */
    public static void endFrame() {
        IrisShaderPair.drain();
        if ((pending == null && retiring == null) || !main()) return;
        if (retiring != null && retiring.here()) retiring.release();
        IrisStagePreparation plan = pending;
        if (plan == null || !plan.here()) return;
        if (!plan.valid()) {
            plan.release();
            return;
        }
        if (plan.cursor >= plan.candidates.size()) return;
        long begin = System.nanoTime();
        try {
            plan.compile(plan.candidates.get(plan.cursor++));
        } catch (RuntimeException | LinkageError ex) {
            plan.release();
            LOGGER.warn("Discarding optional Iris stage preparation", ex);
            return;
        }
        long elapsed = System.nanoTime() - begin;
        plan.total += elapsed;
        plan.worst = Math.max(plan.worst, elapsed);
    }

    private boolean read(int shader, Key key) {
        if (!glIsShader(shader) || glGetShaderi(shader, GL_DELETE_STATUS) != 0
                || glGetShaderi(shader, GL_SHADER_TYPE) != key.target()) return false;
        int size = glGetShaderi(shader, GL_SHADER_SOURCE_LENGTH);
        if (size <= 1 || size > MAX_SOURCE) return false;
        if (scratch == null) scratch = MemoryUtil.memAlloc(MAX_SOURCE);
        scratch.clear().limit(size);
        length[0] = 0;
        glGetShaderSource(shader, length, scratch);
        if (length[0] != size - 1 || scratch.get(size - 1) != 0) return false;
        scratch.limit(size - 1);
        return true;
    }

    // At most one driver compile per frame. A failed speculative compile changes no pack state.
    private void compile(Candidate candidate) {
        int old = ((NativeStage) candidate.program).lattice$stageId();
        Key key = candidate.key;
        if (old <= 0 || privateStages.containsKey(key) || !read(old, key) || scratch.remaining() > available) return;
        int shader = glCreateShader(key.target());
        if (shader == 0) return;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            glShaderSource(shader, stack.pointers(MemoryUtil.memAddress(scratch)), stack.ints(scratch.remaining()));
            glCompileShader(shader);
            if (glGetShaderi(shader, GL_COMPILE_STATUS) == 0) return;
            byte[] bytes = new byte[scratch.remaining()];
            scratch.get(bytes);
            privateStages.put(key, new Stage(shader, ByteBuffer.wrap(bytes)));
            available -= bytes.length;
            copied++;
            shader = 0;
        } finally {
            if (shader != 0) glDeleteShader(shader);
        }
    }

    /**
     * Reports destruction of a pipeline. Only plans bound to that exact instance may change state.
     */
    public static void destroyed(Object pipeline) {
        if (pending != null && pending.owner == pipeline) pending.release();
        if (replacing == null || replacing.owner != pipeline) return;
        replacing.destroyed = true;
        if (nested != 0) replacing.tried = true;
    }

    /** Releases pending stages before the main GL context closes. */
    public static void shutdown() {
        IrisShaderPair.drain();
        if (retiring != null) retiring.release();
        if (pending != null) pending.release();
    }

    private void release() {
        if (pending == this) pending = null;
        if (scratch != null) {
            MemoryUtil.memFree(scratch);
            scratch = null;
        }
        if (!here()) {
            retiring = this;
            return;
        }
        if (retiring == this) retiring = null;
        for (Stage entry : privateStages.values()) glDeleteShader(entry.id);
        LOGGER.debug("Iris level change prepared {} of {} stages, used {}, reclaimed {}, unused {}, "
                        + "total {} ms, peak {} ms", copied, cursor, completed ? adopted.size() : 0, rolledBack,
                privateStages.size() - rolledBack, total / 1e6, worst / 1e6);
        privateStages.clear();
    }

    private static <T> T isolate(Supplier<T> action) {
        nested++;
        try {
            return action.get();
        } finally {
            nested--;
        }
    }

    /**
     * Wraps one level switch on the render thread. The outer switch owns the pending plan and releases
     * unused stages when the callback returns or throws.
     */
    public static void replace(Runnable change) {
        if (replacing != null) {
            isolate(() -> { change.run(); return null; });
            return;
        }
        IrisStagePreparation plan = pending;
        if (plan == null || !main() || !plan.here()) {
            change.run();
            return;
        }
        if (!plan.valid()) {
            plan.release();
            change.run();
            return;
        }
        pending = null;
        replacing = plan;
        try {
            change.run();
        } finally {
            replacing = null;
            plan.release();
        }
    }

    /**
     * Builds the replacement shader map. On failure, roll back only newly adopted stages and propagate
     * the construction error.
     */
    public static <T> T shaderMap(Supplier<T> make) {
        IrisStagePreparation plan = replacing;
        if (constructing != null) return isolate(make);
        if (nested != 0 || plan == null || !plan.destroyed || plan.tried || !main() || !plan.here()) return make.get();
        plan.tried = true;
        constructing = plan;
        try {
            T result = make.get();
            plan.completed = true;
            return result;
        } catch (RuntimeException | Error failure) {
            // Do not close a registered wrapper on a possibly different GL context.
            // Detach only our exact unclosed object and leave native cleanup to its owner.
            for (Receipt receipt : plan.adopted) {
                Map<String, Program> programs = receipt.key.type.getPrograms();
                NativeStage stage = (NativeStage) receipt.wrapper;
                if (!stage.lattice$detachStage(receipt.stage.id)) continue;
                plan.privateStages.put(receipt.key, receipt.stage);
                plan.rolledBack++;
                // Only remove this receipt's entry. A mod may have registered another
                // object under the same name, even with the same ID in a second context.
                programs.remove(receipt.key.name, receipt.wrapper);
            }
            throw failure;
        } finally {
            constructing = null;
        }
    }

    /**
     * Starts a scoped stage lookup for the current replacement, or returns null outside the eligible
     * render thread scope. Close the returned claim after registration.
     */
    public static Claim start(Program.Type type, String name) {
        if (nested != 0 || constructing == null || !main()) return null;
        Claim next = new Claim(new Key(type, name), request);
        request = next;
        return next;
    }

    /**
     * Returns a prepared shader only on an exact source, type, name and GL context match. A match
     * deletes the fresh allocation. Zero leaves that allocation with the caller.
     */
    public static int match(Program.Type type, String name, int fresh) {
        if (nested != 0 || request == null || request.parent != null || request.taken != null
                || request.key.type != type || !request.key.name.equals(name) || !main()) return 0;
        IrisStagePreparation plan = constructing;
        if (plan == null || !plan.here()) return 0;
        Stage prepared = plan.privateStages.get(request.key);
        if (prepared == null || prepared.id == fresh || !plan.read(fresh, request.key)
                || !prepared.source.equals(plan.scratch)) return 0;
        glDeleteShader(fresh);
        IrisShaderPair.replaced(fresh);
        request.taken = prepared;
        return prepared.id;
    }

    /**
     * Tracks one potential stage transfer. Close this on the render thread after the program registry
     * is updated to record the actual owner.
     */
    public static final class Claim implements AutoCloseable {
        private final Key key;
        private final Claim parent;
        private Stage taken;

        private Claim(Key key, Claim parent) {
            this.key = key;
            this.parent = parent;
        }

        @Override public void close() {
            request = parent;
            if (taken == null) return;
            Program program = key.type.getPrograms().get(key.name);
            if (program instanceof NativeStage nativeStage && nativeStage.lattice$stageId() == taken.id) {
                constructing.privateStages.remove(key, taken);
                constructing.adopted.add(new Receipt(key, program, taken));
            }
        }
    }
}
