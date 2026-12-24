package cn.kycraft.lattice.core.networking.rpc;

/**
 * Indicates that {@link RpcSessionManager#checkTimeout()} removed an outstanding request
 * after its deadline was reached. The manager completes the session's future exceptionally with
 * this checked exception.
 */
public class RpcTimeoutException extends Exception {
    /**
     * Creates a timeout failure with the supplied detail message.
     * @param s detail message, available from {@link #getMessage()}
     */
    public RpcTimeoutException(String s) {
        super(s);
    }
}
