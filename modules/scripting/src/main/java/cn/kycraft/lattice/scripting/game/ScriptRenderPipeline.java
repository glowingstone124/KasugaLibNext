package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import cn.kycraft.lattice.rendering.effect.post.FullscreenPassRenderer;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.shader.ShaderParameter;
import cn.kycraft.lattice.shader.ShaderParameterType;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Base script handle for a client-side render pipeline. */
public abstract sealed class ScriptRenderPipeline implements ReusableScriptHandle, ScriptHostResources.Resource
        permits ScriptPostProcessPipeline, ScriptWorldMesh {
    /**
     * Render target declaration.
     *
     * @param name the target name
     * @param scale the target size as a fraction of the view size
     * @param depth whether the target has a depth attachment
     */
    public record Target(String name, float scale, boolean depth) {}
    /**
     * Sampler input declaration.
     *
     * @param target the source render target
     * @param sampler the shader sampler name
     * @param depth whether the depth attachment is sampled
     */
    public record Input(String target, String sampler, boolean depth) {}
    /**
     * Static texture sampler declaration.
     *
     * @param sampler the shader sampler name
     * @param resource the texture resource
     */
    public record Texture(String sampler, ResourceLocation resource) {}
    /**
     * GPU buffer sampler declaration.
     *
     * @param sampler the shader sampler name
     * @param resource the buffer resource
     */
    public record Buffer(String sampler, ResourceLocation resource) {}
    /**
     * One shader or copy stage in a render pipeline.
     *
     * @param shader the shader resource, or {@code null} for a copy stage
     * @param output the output render target
     * @param inputs render-target inputs
     * @param copyDepth whether the stage copies depth data
     * @param textures static texture inputs
     * @param buffers GPU buffer inputs
     * @param uniforms shader uniform definitions
     */
    public record Stage(@Nullable ResourceLocation shader, String output, List<Input> inputs, boolean copyDepth,
                        List<Texture> textures, List<Buffer> buffers, List<ShaderParameter> uniforms) {
        static Stage copy(String output, String source, boolean depth) {
            return new Stage(null, output, List.of(new Input(source, "", false)), depth,
                    List.of(), List.of(), List.of());
        }
    }
    /**
     * Validated render pipeline definition.
     *
     * @param targets render targets declared by the pipeline
     * @param passes pipeline stages in execution order
     * @param priority the ordering priority relative to other pipelines
     * @param view the optional camera view identifier
     */
    public record Definition(List<Target> targets, List<Stage> passes, int priority, @Nullable String view) {
        static Definition parse(JsonObject json) {
            ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(json);
            JsonArray passes = array(json.remove("passes"), 1, 8, "passes");
            List<Stage> stages = new ArrayList<>();
            List<Target> targets = new ArrayList<>();
            boolean depth = false;
            String source = "scene";
            for (int i = 0; i < passes.size(); i++) {
                ScriptContentDefinitions.Options fields = fields(passes.get(i), "pass");
                String shader = fields.string("shader", "");
                if (shader.isEmpty()) throw new IllegalArgumentException("Post-process pass requires a shader resource");
                String color = sampler(fields.string("colorSampler", "SceneSampler"));
                String depthSampler = fields.string("depthSampler", "");
                if (color.equals(depthSampler)) throw new IllegalArgumentException("Color and depth samplers must have different names");
                float scale = fields.number("scale", 1, .125F, 1);
                boolean last = i == passes.size() - 1;
                String output = last ? "main" : "pass_" + i;
                if (last && scale != 1) throw new IllegalArgumentException("The final pass uses the view size");
                if (!last) targets.add(new Target(output, scale, false));
                List<Input> inputs = new ArrayList<>();
                inputs.add(new Input(source, color, false));
                if (!depthSampler.isEmpty()) {
                    depth = true;
                    inputs.add(new Input("scene", sampler(depthSampler), true));
                }
                stages.add(shader(fields, GameData.id(shader), output, inputs));
                fields.finish();
                source = output;
            }
            targets.addFirst(new Target("scene", 1, depth));
            stages.addFirst(Stage.copy("scene", "main", depth));
            return finish(options, targets, stages);
        }

        static Definition graph(JsonObject json) {
            ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(json);
            JsonArray targets = array(json.remove("targets"), 0, 8, "targets");
            JsonArray stages = array(json.remove("passes"), 1, 12, "passes");
            List<Target> declared = new ArrayList<>();
            Set<String> names = new HashSet<>();
            names.add("main");
            for (JsonElement entry : targets) {
                ScriptContentDefinitions.Options target = fields(entry, "target");
                String name = name(target.string("id", ""));
                if (!names.add(name)) throw new IllegalArgumentException("Duplicate render target: " + name);
                float scale = target.number("scale", 1f, .125f, 1f);
                boolean depth = target.flag("depth", false);
                if (depth && scale != 1f) throw new IllegalArgumentException("Depth targets use the view size");
                target.finish();
                declared.add(new Target(name, scale, depth));
            }
            List<Stage> passes = new ArrayList<>();
            Set<String> writers = new HashSet<>();
            Set<String> depths = new HashSet<>();
            depths.add("main");
            for (Target target : declared) if (target.depth()) depths.add(target.name());
            for (JsonElement entry : stages) {
                ScriptContentDefinitions.Options pass = fields(entry, "pass");
                String output = reference(pass.string("to", ""), names);
                if (!writers.add(output)) throw new IllegalArgumentException("Multiple writers for render target: " + output);
                passes.add(pass.values().has("copy") ? copy(pass, output, names, depths) : shader(pass, output, names, depths));
                pass.finish();
            }
            if (!writers.contains("main")) throw new IllegalArgumentException("A post-process graph must write the main view");
            return finish(options, declared, passes);
        }

        private static Stage copy(ScriptContentDefinitions.Options pass, String output, Set<String> names, Set<String> depths) {
            String source = reference(pass.string("copy", ""), names);
            boolean depth = pass.flag("copyDepth", false);
            if (depth && (!depths.contains(source) || !depths.contains(output))) {
                throw new IllegalArgumentException("A depth copy requires depth on both render targets");
            }
            return Stage.copy(output, source, depth);
        }

        private static Stage shader(ScriptContentDefinitions.Options pass, String output, Set<String> names, Set<String> depths) {
            ResourceLocation shader = GameData.id(pass.string("shader", ""));
            List<Input> inputs = new ArrayList<>();
            JsonArray samplers = array(pass.values().remove("inputs"), 0, 8, "inputs");
            Set<String> bound = new HashSet<>();
            for (JsonElement entry : samplers) {
                ScriptContentDefinitions.Options input = fields(entry, "input");
                String sampler = sampler(input.string("sampler", ""));
                if (!bound.add(sampler)) throw new IllegalArgumentException("Duplicate sampler: " + sampler);
                String source = reference(input.string("target", ""), names);
                boolean depth = input.flag("depth", false);
                if (depth && !depths.contains(source)) throw new IllegalArgumentException("Render target has no depth: " + source);
                inputs.add(new Input(source, sampler, depth));
                input.finish();
            }
            return shader(pass, shader, output, inputs);
        }

        private static Stage shader(ScriptContentDefinitions.Options pass, ResourceLocation shader, String output, List<Input> inputs) {
            List<Texture> textures = new ArrayList<>();
            Set<String> bound = new HashSet<>();
            for (Input input : inputs) bound.add(input.sampler());
            for (JsonElement entry : array(pass.values().remove("textures"), 0, 8, "textures")) {
                ScriptContentDefinitions.Options texture = fields(entry, "texture");
                String sampler = sampler(texture.string("sampler", ""));
                if (!bound.add(sampler)) throw new IllegalArgumentException("Duplicate sampler: " + sampler);
                textures.add(new Texture(sampler, GameData.id(texture.string("texture", ""))));
                texture.finish();
            }
            if (bound.size() > FullscreenPassRenderer.MINECRAFT_TEXTURE_UNITS) {
                throw new IllegalArgumentException("A post-process pass supports at most "
                        + FullscreenPassRenderer.MINECRAFT_TEXTURE_UNITS + " color, depth and texture samplers");
            }
            List<ShaderParameter> uniforms = new ArrayList<>();
            for (JsonElement entry : array(pass.values().remove("uniforms"), 0, 16, "uniforms")) {
                ScriptContentDefinitions.Options uniform = fields(entry, "uniform");
                String name = sampler(uniform.string("name", ""));
                if (!bound.add(name)) throw new IllegalArgumentException("Duplicate shader binding: " + name);
                ShaderParameterType type = ShaderParameterType.valueOf(uniform.string("type", "float").toUpperCase(Locale.ROOT));
                double minimum = uniform.numberInRange("min", type == ShaderParameterType.BOOLEAN ? 0 : -1e6, -1e9, 1e9);
                double maximum = uniform.numberInRange("max", type == ShaderParameterType.BOOLEAN ? 1 : 1e6, -1e9, 1e9);
                double[] values = uniformValues(uniform.values().remove("value"));
                Number[] defaults = new Number[values.length];
                for (int i = 0; i < values.length; i++) defaults[i] = values[i];
                uniforms.add(ShaderParameter.builder(name, name, type).range(minimum, maximum).defaultValues(defaults).build());
                uniform.finish();
            }
            List<Buffer> buffers = new ArrayList<>();
            for (JsonElement entry : array(pass.values().remove("buffers"), 0, 8, "buffers")) {
                ScriptContentDefinitions.Options buffer = fields(entry, "buffer");
                String sampler = sampler(buffer.string("sampler", ""));
                if (!bound.add(sampler)) throw new IllegalArgumentException("Duplicate sampler: " + sampler);
                buffers.add(new Buffer(sampler, GameData.id(buffer.string("buffer", ""))));
                buffer.finish();
            }
            return new Stage(shader, output, List.copyOf(inputs), false, List.copyOf(textures),
                    List.copyOf(buffers), List.copyOf(uniforms));
        }

        private static Definition finish(ScriptContentDefinitions.Options options, List<Target> targets, List<Stage> stages) {
            int priority = options.integer("priority", 0, -1000, 1000);
            String view = options.string("view", "");
            if (view.length() > 160) throw new IllegalArgumentException("Camera view ID is too long");
            options.finish();
            return new Definition(List.copyOf(targets), List.copyOf(stages), priority, view.isEmpty() ? null : view);
        }

        private static ScriptContentDefinitions.Options fields(JsonElement entry, String label) {
            if (!entry.isJsonObject()) throw new IllegalArgumentException("Expected a post-process " + label + " object");
            return new ScriptContentDefinitions.Options(entry.getAsJsonObject());
        }

        private static JsonArray array(@Nullable JsonElement value, int min, int max, String label) {
            if (value == null && min == 0) return new JsonArray();
            if (!(value instanceof JsonArray entries) || entries.size() < min || entries.size() > max) {
                throw new IllegalArgumentException("Expected between " + min + " and " + max + " post-process " + label);
            }
            return entries;
        }

        private static String name(String name) {
            if (!name.matches("[a-z][a-z0-9_-]{0,31}")) throw new IllegalArgumentException("Invalid render target name: " + name);
            return name;
        }

        private static String reference(String name, Set<String> names) {
            if (!names.contains(name)) throw new IllegalArgumentException("Undeclared render target: " + name);
            return name;
        }

        private static String sampler(String name) {
            if (!name.matches("[A-Za-z_][A-Za-z_0-9]{0,63}")) throw new IllegalArgumentException("Invalid sampler name");
            return name;
        }
    }

    static double[] uniformValues(@Nullable JsonElement value) {
        if (value instanceof JsonArray array && !array.isEmpty() && array.size() <= 16) {
            double[] values = new double[array.size()];
            for (int i = 0; i < values.length; i++) values[i] = uniformNumber(array.get(i));
            return values;
        }
        return new double[]{uniformNumber(value)};
    }

    private static double uniformNumber(@Nullable JsonElement value) {
        if (value != null && value.isJsonPrimitive()) {
            if (value.getAsJsonPrimitive().isBoolean()) return value.getAsBoolean() ? 1 : 0;
            if (value.getAsJsonPrimitive().isNumber()) return GameData.coordinate(value.getAsNumber());
        }
        throw new IllegalArgumentException("Expected a shader uniform value");
    }

    /** Operations provided by a client-side render pipeline implementation. */
    public interface Pipeline {
        /**
         * Returns whether the pipeline has been closed.
         *
         * @return whether the pipeline is closed
         */
        boolean isClosed();
        /**
         * Returns a snapshot of pipeline state.
         *
         * @return the pipeline state snapshot
         */
        Map<String, Object> snapshot();
        /**
         * Enables or disables the pipeline.
         *
         * @param enabled whether the pipeline should render
         */
        void enabled(boolean enabled);
        /** Releases pipeline resources. */
        void close();
    }

    private final ScriptGame game;
    private final Pipeline pipeline;

    ScriptRenderPipeline(ScriptGame game, Pipeline pipeline) {
        this.game = game;
        this.pipeline = pipeline;
    }

    /**
     * Reports the pipeline state snapshot.
     *
     * @param done the callback receiving pipeline state
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void get(ScriptFunction done) throws ScriptException { game.call(done, pipeline::snapshot); }

    /**
     * Enables or disables the pipeline.
     *
     * @param enabled whether the pipeline should render
     * @param done the callback receiving whether the update was applied
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void enabled(boolean enabled, ScriptFunction done) throws ScriptException {
        game.call(done, () -> {
            if (isClosed()) return false;
            pipeline.enabled(enabled);
            return true;
        });
    }

    /**
     * Closes the pipeline.
     *
     * @param done the callback receiving whether the pipeline was closed
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void remove(ScriptFunction done) throws ScriptException {
        game.call(done, () -> {
            if (isClosed()) return false;
            close();
            return true;
        });
    }

    @Override public boolean isClosed() { return pipeline.isClosed(); }
    @Override public void close() { pipeline.close(); }
}
