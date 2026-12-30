package cn.kycraft.lattice.compat.iris.stages;

import com.mojang.blaze3d.shaders.Program;
import com.mojang.blaze3d.systems.RenderSystem;
import net.irisshaders.iris.pipeline.programs.ShaderKey;
import net.minecraft.client.renderer.ShaderInstance;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GLCapabilities;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.function.Function;

import static org.lwjgl.opengl.GL20C.*;

/** A fragment compile failure can strand its vertex under a name the next pack will reuse. */
public final class IrisShaderPair {
    // Every entry is an outstanding native name. Drain on entry to each owning
    // context. A global cut-off would leave stale vertex wrappers in the map.
    private static final ArrayList<Deletion> deferred = new ArrayList<>();
    private static IrisShaderPair building;
    private static Attempt compiling;
    private record Deletion(long window, WeakReference<GLCapabilities> gl, int shader, boolean incomplete) {}

    private final String name;
    private boolean vertexSeen;
    private final Program borrowedFragment;
    private long window;
    private GLCapabilities gl;
    private Program vertex;
    private int id;

    private IrisShaderPair(String name) {
        this.name = name;
        vertexSeen = Program.Type.VERTEX.getPrograms().containsKey(name);
        borrowedFragment = Program.Type.FRAGMENT.getPrograms().get(name);
    }

    private static GLCapabilities current() {
        try {
            return GL.getCapabilities();
        } catch (IllegalStateException absent) {
            return null;
        }
    }

    private static IrisShaderPair begin(ShaderKey key) {
        if (key == null) return null;
        if (GLFW.glfwGetCurrentContext() == 0 || current() == null) return null;
        drain();
        return new IrisShaderPair(key.getName());
    }

    /**
     * Runs the factory once. If construction fails on the render thread, retire any unpaired vertex
     * stage owned by this attempt, then propagate the failure.
     */
    public static ShaderInstance create(ShaderKey key, Function<ShaderKey, ShaderInstance> factory) {
        if (!RenderSystem.isOnRenderThread()) return factory.apply(key);
        IrisShaderPair outer = building;
        IrisShaderPair pair = begin(key);
        building = pair;
        try {
            return factory.apply(key);
        } catch (RuntimeException | Error failure) {
            if (pair != null) pair.rollback();
            throw failure;
        } finally {
            building = outer;
        }
    }

    private void rollback() {
        if (vertex == null || id <= 0) return;
        // A later import might register its own fragment under this key.
        if (borrowedFragment != null && Program.Type.FRAGMENT.getPrograms().get(name) == borrowedFragment) return;
        // Precompiled stages already have an ownership receipt on the enclosing ShaderMap.
        if (IrisStagePreparation.owns(vertex, id)) return;
        if (!((IrisStagePreparation.NativeStage) vertex).lattice$detachStage(id)) return;
        Program.Type.VERTEX.getPrograms().remove(name, vertex);
        retire(window, gl, id, false);
    }

    private static void retire(long window, GLCapabilities gl, int shader, boolean incomplete) {
        if (window == GLFW.glfwGetCurrentContext() && gl == current()) {
            delete(shader, incomplete);
            return;
        }
        deferred.add(new Deletion(window, new WeakReference<>(gl), shader, incomplete));
    }

    private static void delete(int shader, boolean incomplete) {
        // A failed import can unwind before the driver sees the source. Only
        // reclaim the unregistered name if it is still a failed shader.
        if (incomplete && (!glIsShader(shader) || glGetShaderi(shader, GL_COMPILE_STATUS) != 0
                || glGetShaderi(shader, GL_DELETE_STATUS) != 0)) return;
        glDeleteShader(shader);
    }

    // A callback can switch to another context, where even an identical numeric name is unrelated.
    // Do not keep a context alive solely to delete one failed stage.
    static void drain() {
        if (deferred.isEmpty() || !RenderSystem.isOnRenderThread()) return;
        long window = GLFW.glfwGetCurrentContext();
        GLCapabilities gl = current();
        for (int i = deferred.size() - 1; i >= 0; i--) {
            Deletion item = deferred.get(i);
            GLCapabilities owner = item.gl.get();
            if (owner != null) {
                if (owner != gl || item.window != window) continue;
                delete(item.shader, item.incomplete);
            }
            deferred.remove(i);
        }
    }

    /**
     * Opens a stage attempt during render-thread construction, or returns null outside it. Close the
     * attempt in the calling scope.
     */
    public static Attempt start(Program.Type type, String name) {
        if (!RenderSystem.isOnRenderThread() || building == null) return null;
        return new Attempt(type, name);
    }

    /** Imports can fail between glCreateShader and glShaderSource. */
    public static void created(Program.Type type, String name, int shader) {
        if (!RenderSystem.isOnRenderThread() || compiling == null || building != compiling.pair
                || compiling.fresh != 0 || compiling.type != type || !compiling.name.equals(name)
                || !building.name.equals(name)) return;
        compiling.window = GLFW.glfwGetCurrentContext();
        compiling.gl = current();
        if (compiling.window != 0 && compiling.gl != null) compiling.fresh = shader;
    }

    static void replaced(int shader) {
        if (compiling != null && compiling.fresh == shader) compiling.fresh = 0;
    }

    /**
     * One shader import. Closing restores the previous attempt and retires failed native allocations on
     * their owning GL context.
     */
    public static final class Attempt implements AutoCloseable {
        private final IrisShaderPair pair = building;
        private final Attempt parent = compiling;
        private final Program.Type type;
        private final String name;
        private int fresh;
        private long window;
        private GLCapabilities gl;

        private Attempt(Program.Type type, String name) {
            this.type = type;
            this.name = name;
            compiling = this;
        }

        /**
         * Transfers the newly imported stage to the registered program and records its ownership for
         * pair rollback.
         */
        public void registered(Program program) {
            int allocated = fresh;
            fresh = 0;
            if (parent != null && parent.pair == pair) return;
            if (!pair.name.equals(name) || type.getPrograms().get(name) != program) return;
            if (type == Program.Type.FRAGMENT) {
                pair.vertex = null;
                return;
            }
            if (type != Program.Type.VERTEX || pair.vertexSeen) return;
            // A warm stage belongs to the enclosing ShaderMap, but it still
            // occupies the first vertex slot. A later same-name write is unrelated.
            pair.vertexSeen = true;
            if (allocated <= 0 || !(program instanceof IrisStagePreparation.NativeStage stage)
                    || stage.lattice$stageId() != allocated) return;
            // Source loading can switch contexts before glCreateShader. Only
            // the context recorded at allocation owns the native stage.
            pair.vertex = program;
            pair.id = allocated;
            pair.window = window;
            pair.gl = gl;
        }

        @Override public void close() {
            compiling = parent;
            if (fresh != 0) retire(window, gl, fresh, true);
        }
    }
}
