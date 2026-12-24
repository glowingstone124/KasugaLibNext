package cn.kycraft.lattice.rendering.models.mc.scene.display;

import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.*;
import java.util.List;

/**
 * Logical layer-reveal clock used by model displays. Game-tick controller evaluations advance
 * playback; render-time progress samples interpolate without advancing the clock.
 */
public final class LayerStackAnimation implements RuntimeController<Void> {
    /**
     * Current playback phase for the progressive layer reveal.
     */
    public enum State {
        /**
         * Advances elapsed time on game ticks.
         */
        PLAYING,
        /**
         * Holds the sampled layer position until playback resumes.
         */
        PAUSED,
        /**
         * Shows all configured layers.
         */
        COMPLETE
    }
    private State state=State.COMPLETE;
    private double previous,elapsed;
    private double secondsPerLayer=.35;
    private int layers;
    /**
     * Creates a controller with every layer initially visible. Call {@link #play()} to reveal them
     * progressively from the beginning.
     * @param layers number of source layers, including zero
     * @throws IllegalArgumentException when the count is negative
     */
    public LayerStackAnimation(int layers) {
        if(layers<0)throw new IllegalArgumentException("Layer count must be nonnegative");
        this.layers=layers;
    }
    /**
     * Sets the time for one layer and rescales the stored times to preserve the current fractional
     * layer position.
     * @param value finite positive duration in seconds per layer
     * @return this controller
     * @throws IllegalArgumentException when the duration is non-finite or not positive
     */
    public LayerStackAnimation secondsPerLayer(double value) {
        if(!Double.isFinite(value)||value<=0)throw new IllegalArgumentException("Layer duration must be positive");
        double ratio=value/secondsPerLayer;elapsed*=ratio;previous*=ratio;
        secondsPerLayer=value;return this;
    }
    /**
     * Reads the time allocated to each layer; a new controller starts at 0.35 seconds.
     * @return seconds per layer
     */
    public double secondsPerLayer() { return secondsPerLayer; }
    /**
     * Restarts at the first layer. An empty stack is immediately complete.
     * @return this controller
     */
    public LayerStackAnimation play() { previous=elapsed=0;state=layers==0?State.COMPLETE:State.PLAYING;return this; }
    /**
     * Freezes active playback at the last elapsed tick time and leaves other states unchanged.
     * @return this controller
     */
    public LayerStackAnimation pause() { if(state==State.PLAYING){state=State.PAUSED;previous=elapsed;}return this; }
    /**
     * Continues a paused stack from its held position.
     * @return this controller
     */
    public LayerStackAnimation resume() { if(state==State.PAUSED)state=State.PLAYING;return this; }
    /**
     * Moves the clock to the end and marks the entire stack visible.
     * @return this controller
     */
    public LayerStackAnimation showAll() { state=State.COMPLETE;previous=elapsed=layers*secondsPerLayer;return this; }
    /**
     * Reads the current playback phase.
     * @return playing, paused or complete state
     */
    public State state() { return state; }
    /**
     * Changes the layer count and shows the whole new stack, even if it had been playing or paused.
     * @param count replacement layer count
     * @throws IllegalArgumentException when the count is negative
     */
    public void layers(int count) { if(count<0)throw new IllegalArgumentException();layers=count;showAll(); }
    /**
     * Samples the number of revealed layers plus the entering layer's fraction. During playback
     * finite interpolation values are clamped to the previous-to-current tick interval; a paused
     * stack returns its held position, and a completed stack returns the layer count.
     * @param partialTick interpolation fraction between the previous and current game tick
     * @return fractional layer progress
     */
    public double progress(float partialTick) {
        if(state==State.COMPLETE)return layers;
        double t=state==State.PAUSED?elapsed:previous+(elapsed-previous)*Math.clamp(partialTick,0,1);
        return Math.clamp(t/secondsPerLayer,0,layers);
    }
    /**
     * Captures the current and previous elapsed times and playback state for rollback of a controller
     * step. Layer count and configured speed are separate settings.
     * @return checkpoint that restores the captured clock state
     */
    @Override public ControllerCheckpoint beginStep() {
        double before=elapsed,prev=previous;State old=state;
        return ()->{elapsed=before;previous=prev;state=old;};
    }
    /**
     * Advances a playing stack only for a game-tick advance. Reaching the end marks it complete;
     * this controller produces no output payload, commands or events.
     * @param request controller evaluation containing the time step and its cause
     * @return an empty control frame
     */
    @Override public ControlFrame<Void> evaluate(ControlEvaluationRequest<Void> request) {
        if(state==State.PLAYING && request.timeStep().cause()==ScopeAdvanceCause.GAME_TICK) {
            previous=elapsed;elapsed=Math.min(layers*secondsPerLayer,elapsed+request.timeStep().deltaSeconds());
            if(elapsed>=layers*secondsPerLayer)state=State.COMPLETE;
        }
        return new ControlFrame<>(null,List.of(),List.of());
    }
}
