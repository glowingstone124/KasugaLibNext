package cn.kycraft.lattice.rendering.models.mc.proxies;

import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxyAttachToken;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxySession;
import org.jetbrains.annotations.Nullable;

/**
 * MC host-facing lifecycle seam for the new proxy kernel.
 *
 * <p>This interface deliberately has no {@code StateMachine<?>} accessor. Hosts expose an explicit
 * attach token and only forward lifecycle/tick events.
 */
public interface ProxySessionHost {

    /**
     * Supplies the attachment identity used by the proxy runtime to track this host.
     *
     * @return attachment token for the host
     */
    ProxyAttachToken proxyAttachToken();

    /**
     * Reads the host's stored session without attaching or advancing it.
     *
     * @return the current session reference, or null if the slot is empty
     */
    @Nullable ProxySession<?, ?, ?, ?, ?> proxySession();

    /**
     * Stores or clears the host's attachment slot. To retire a session rather than just clear
     * the reference, use {@link #closeProxySession()}.
     *
     * @param session session to store, or null to clear the slot
     */
    void proxySession(@Nullable ProxySession<?, ?, ?, ?, ?> session);

    /**
     * Clears the host's slot before closing the previously stored session, if any.
     * A later call on an empty slot has no session to close.
     */
    default void closeProxySession() {
        ProxySession<?, ?, ?, ?, ?> session = proxySession();
        proxySession(null);
        if (session != null) {
            session.close();
        }
    }
}
