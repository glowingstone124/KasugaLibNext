package cn.kycraft.lattice.registration.lattice.document;

import cn.kycraft.lattice.content.document.DocumentComponentRenderer;

import java.util.function.Supplier;

/**
 * Provides the renderer for document components of a given value type. The built-in
 * client registry calls this supplier when registering its component renderer.
 *
 * @param <T> Java value type of the document component
 */
public interface DocumentComponentRendererSupplier<T> {
    /**
     * Produces the renderer stored for subsequent document item draws.
     *
     * @return a renderer accepting component values of type {@code T}
     */
    public DocumentComponentRenderer<T> get();
}
