package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** A world draw registration whose geometry can be replaced on the owning client thread. */
public final class ScriptWorldMesh extends ScriptRenderPipeline {
    static final int MAX_DEFINITION_LENGTH = 262_144;
    private static final int MAX_VERTICES = 2048;

    /** World render stages at which a mesh can be drawn. */
    public enum Phase {
        /** After the sky. */
        AFTER_SKY,
        /** After solid blocks. */
        AFTER_SOLID_BLOCKS,
        /** After cutout-mipped blocks. */
        AFTER_CUTOUT_MIPPED_BLOCKS,
        /** After cutout blocks. */
        AFTER_CUTOUT_BLOCKS,
        /** After entities. */
        AFTER_ENTITIES,
        /** After block entities. */
        AFTER_BLOCK_ENTITIES,
        /** After translucent blocks. */
        AFTER_TRANSLUCENT_BLOCKS,
        /** After tripwire blocks. */
        AFTER_TRIPWIRE_BLOCKS,
        /** After particles. */
        AFTER_PARTICLES,
        /** After weather. */
        AFTER_WEATHER,
        /** At the end of the level render. */
        AFTER_LEVEL
    }

    /** Primitive topology used by mesh vertices. */
    public enum Primitive {
        /** Three vertices per primitive. */
        TRIANGLES(3),
        /** Four vertices per primitive. */
        QUADS(4),
        /** Two vertices per debug line. */
        DEBUG_LINES(2);

        private final int size;
        Primitive(int size) { this.size = size; }
    }

    /** Blend mode used by a mesh pipeline. */
    public enum Blend {
        /** Disables blending. */
        NONE,
        /** Uses translucent blending. */
        TRANSLUCENT,
        /** Uses additive blending. */
        ADDITIVE
    }

    /**
     * One mesh vertex.
     *
     * @param x the world x coordinate
     * @param y the world y coordinate
     * @param z the world z coordinate
     * @param color the packed ARGB color
     * @param u the texture u coordinate
     * @param v the texture v coordinate
     */
    public record Vertex(double x, double y, double z, int color, float u, float v) {}

    /**
     * Validated world mesh definition.
     *
     * @param phase the world render phase
     * @param primitive the primitive topology
     * @param blend the blend mode
     * @param depthTest whether depth testing is enabled
     * @param depthWrite whether depth writes are enabled
     * @param cull whether back-face culling is enabled
     * @param priority the pipeline priority
     * @param view the optional camera view identifier
     * @param texture the optional texture resource
     * @param shader the optional shader resource
     * @param vertices the initial mesh vertices
     */
    public record Definition(Phase phase, Primitive primitive, Blend blend, boolean depthTest,
                             boolean depthWrite, boolean cull, int priority, @Nullable String view,
                             @Nullable ResourceLocation texture, @Nullable ResourceLocation shader,
                             List<Vertex> vertices) {
        static Definition parse(JsonObject json) {
            ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(json);
            Phase phase = option(Phase.class, options.string("phase", "after_particles"));
            Primitive primitive = option(Primitive.class, options.string("primitive", "triangles"));
            Blend blend = option(Blend.class, options.string("blend", "none"));
            boolean depthTest = options.flag("depthTest", true);
            boolean depthWrite = options.flag("depthWrite", depthTest && blend == Blend.NONE);
            boolean cull = options.flag("cull", false);
            int priority = options.integer("priority", 0, -1000, 1000);
            String view = options.string("view", "");
            if (view.length() > 160) throw new IllegalArgumentException("Camera view ID is too long");
            ResourceLocation texture = resource(options.string("texture", ""));
            ResourceLocation shader = resource(options.string("shader", ""));
            List<Vertex> vertices = geometry(json.remove("vertices"), primitive, texture != null);
            options.finish();
            return new Definition(phase, primitive, blend, depthTest, depthWrite, cull, priority,
                    view.isEmpty() ? null : view, texture, shader, vertices);
        }
    }

    /** Operations provided by a client-side world mesh implementation. */
    public interface Mesh extends Pipeline {
        /**
         * Replaces mesh geometry.
         *
         * @param vertices the replacement vertices
         */
        void vertices(List<Vertex> vertices);
    }

    private final ScriptGame game;
    private final Mesh mesh;
    private final Primitive primitive;
    private final boolean textured;

    ScriptWorldMesh(ScriptGame game, Definition definition, Mesh mesh) {
        super(game, mesh);
        this.game = game;
        this.mesh = mesh;
        primitive = definition.primitive();
        textured = definition.texture() != null;
    }

    /**
     * Replaces mesh geometry from a script array.
     *
     * @param definition vertex array definition
     * @param done callback receiving whether the update was applied
     * @throws ScriptException if the definition or callback cannot be processed
     */
    @Api public void vertices(ScriptValue definition, ScriptFunction done) throws ScriptException {
        List<Vertex> replacement = geometry(GameData.json(definition, MAX_DEFINITION_LENGTH), primitive, textured);
        game.call(done, () -> {
            if (isClosed()) return false;
            mesh.vertices(replacement);
            return true;
        });
    }

    private static List<Vertex> geometry(@Nullable JsonElement value, Primitive primitive, boolean textured) {
        if (!(value instanceof JsonArray elements) || elements.size() > MAX_VERTICES || elements.size() % primitive.size != 0) {
            throw new IllegalArgumentException("Expected up to 2048 vertices in groups of " + primitive.size);
        }
        List<Vertex> vertices = new ArrayList<>(elements.size());
        int vertexSize = textured ? 6 : 4;
        for (JsonElement element : elements) {
            if (!(element instanceof JsonArray vertex) || vertex.size() != vertexSize) {
                throw new IllegalArgumentException("Each vertex requires " + vertexSize + " numbers");
            }
            double color = number(vertex, 3, 0, 0xffff_ffffL);
            if (color != Math.rint(color)) throw new IllegalArgumentException("Expected an integer ARGB color");
            vertices.add(new Vertex(number(vertex, 0, -30_000_000, 30_000_000),
                    number(vertex, 1, -30_000_000, 30_000_000), number(vertex, 2, -30_000_000, 30_000_000),
                    (int) (long) color, textured ? (float) number(vertex, 4, -1024, 1024) : 0,
                    textured ? (float) number(vertex, 5, -1024, 1024) : 0));
        }
        return List.copyOf(vertices);
    }

    private static double number(JsonArray vertex, int index, double minimum, double maximum) {
        JsonElement value = vertex.get(index);
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException("Expected a number at vertex index " + index);
        }
        double number = value.getAsDouble();
        if (!Double.isFinite(number) || number < minimum || number > maximum) {
            throw new IllegalArgumentException("Vertex value is out of range at index " + index);
        }
        return number;
    }

    private static <E extends Enum<E>> E option(Class<E> type, String name) {
        return Enum.valueOf(type, name.toUpperCase(Locale.ROOT));
    }

    private static @Nullable ResourceLocation resource(String value) {
        return value.isEmpty() ? null : GameData.id(value);
    }
}
