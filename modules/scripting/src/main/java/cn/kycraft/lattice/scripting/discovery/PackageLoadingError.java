package cn.kycraft.lattice.scripting.discovery;

import java.io.IOException;

/** Runtime failure reported while discovering a script package. */
public class PackageLoadingError extends RuntimeException{
    /**
     * Wraps an I/O failure.
     *
     * @param e the I/O failure
     */
    public PackageLoadingError(IOException e) {
        super(e);
    }

    /**
     * Creates an error with a message.
     *
     * @param s the error message
     */
    public PackageLoadingError(String s) {
        super(s);
    }

    /**
     * Wraps an arbitrary package loading failure.
     *
     * @param cause the underlying failure
     */
    public PackageLoadingError(Throwable cause) {
        super(cause);
    }
}
