package cn.kycraft.lattice.rendering.models.uml.loaders.serial;

import cn.kycraft.lattice.rendering.models.uml.loaders.ModelLoader;
import lombok.Getter;

import java.util.Stack;

/**
 * Last-in, first-out stack of context frames for a serial model loader. Removing a
 * frame and finishing it are separate operations unless {@link #buildAndPop()} is used.
 *
 * @param <E> frame type with a build callback for this stack
 */
public class SerialContext<E extends ContextData<E>> {

    private final Stack<E> stack;

    @Getter
    private final ModelLoader loader;

    /**
     * Creates an empty stack associated with the supplied loader.
     *
     * @param loader model loader associated with this stack
     */
    public SerialContext(ModelLoader loader) {
        this.loader = loader;
        this.stack = new Stack<>();
    }

    /**
     * Places the supplied frame on top without building it.
     *
     * @param context frame to retain
     */
    public void push(E context) {
        stack.push(context);
    }

    /**
     * Removes the top frame without invoking its build callback.
     *
     * @return the removed frame
     * @throws java.util.EmptyStackException if the stack is empty
     */
    public E pop() {
        return stack.pop();
    }

    /**
     * Removes the top frame first, then invokes its build callback with this stack.
     * The callback sees the remaining frames; a callback failure does not undo the pop.
     *
     * @return the removed frame after its callback completes
     * @throws java.util.EmptyStackException if the stack is empty
     */
    public E buildAndPop() {
        E context = pop();
        context.build(this);
        return context;
    }

    /**
     * Counts the frames currently on this stack.
     *
     * @return current frame count
     */
    public int depth() {
        return stack.size();
    }

    /**
     * Tests whether any frame remains on the stack.
     *
     * @return true when the depth is zero
     */
    public boolean isEmpty() {
        return stack.isEmpty();
    }

    /**
     * Returns the top frame without removing or building it.
     *
     * @return current top frame
     * @throws java.util.EmptyStackException if the stack is empty
     */
    public E peek() {
        return stack.peek();
    }

    /**
     * Discards all stacked frames without running their build callbacks.
     */
    public void clear() {
        stack.clear();
    }
}
