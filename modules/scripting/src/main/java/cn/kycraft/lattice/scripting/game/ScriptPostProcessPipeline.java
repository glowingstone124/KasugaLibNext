package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptValue;

import java.util.List;

/** Script handle for a post-process pipeline with shader uniform access. */
public final class ScriptPostProcessPipeline extends ScriptRenderPipeline {
        /** Uniform operations exposed by a post-process implementation. */
    public interface Passes extends Pipeline {
        /**
         * Updates a shader uniform.
         *
         * @param output the post-process output name
         * @param name the uniform name
         * @param values the uniform values
         */
        void setUniform(String output, String name, double[] values);
        /**
         * Reads a shader uniform.
         *
         * @param output the post-process output name
         * @param name the uniform name
         * @return the uniform values
         */
        List<Double> uniform(String output, String name);
    }

    private final ScriptGame game;
    private final Passes passes;

    ScriptPostProcessPipeline(ScriptGame game, Passes passes) {
        super(game, passes);
        this.game = game;
        this.passes = passes;
    }

    /**
     * Sets a shader uniform on a post-process output.
     *
     * @param output the post-process output name
     * @param name the uniform name
     * @param value the uniform value or array
     * @param done the callback receiving whether the update was applied
     * @throws ScriptException if the value or callback is invalid
     */
    @Api public void setUniform(String output, String name, ScriptValue value, ScriptFunction done) throws ScriptException {
        double[] values = uniformValues(GameData.json(value, 1024));
        game.call(done, () -> {
            if (isClosed()) return false;
            passes.setUniform(output, name, values);
            return true;
        });
    }

    /**
     * Reads a shader uniform from a post-process output.
     *
     * @param output the post-process output name
     * @param name the uniform name
     * @param done the callback receiving the uniform values
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void uniform(String output, String name, ScriptFunction done) throws ScriptException {
        game.call(done, () -> {
            if (isClosed()) throw new IllegalStateException("Post-process pipeline is closed");
            return passes.uniform(output, name);
        });
    }
}
