package cn.kycraft.lattice.scripting;

import org.slf4j.Logger;

/** Console sink used by script engines for diagnostic output. */
public interface ScriptConsole {
    /**
     * Writes a general log message.
     *
     * @param message message text
     */
    void log(String message);
    /**
     * Writes a warning message.
     *
     * @param message message text
     */
    void warn(String message);
    /**
     * Writes a debug message.
     *
     * @param message message text
     */
    void debug(String message);
    /**
     * Writes an informational message.
     *
     * @param message message text
     */
    void info(String message);
    /**
     * Writes an error message.
     *
     * @param message message text
     */
    void error(String message);

    /**
     * Returns a console that discards all output.
     *
     * @return no-op console
     */
    static ScriptConsole noop() {
        return NoopScriptConsole.INSTANCE;
    }

    /**
     * Creates a console that delegates all output to an SLF4J logger.
     *
     * @param logger logger receiving messages
     * @return logger-backed console
     */
    static ScriptConsole slf4j(Logger logger) {
        return new Slf4jScriptConsole(logger);
    }

    /**
     * Returns a console that routes errors to {@code System.err} and suppresses other output.
     *
     * @return stderr console
     */
    static ScriptConsole errorsToStderr() {
        return ErrorsOnlyScriptConsole.INSTANCE;
    }
}

class NoopScriptConsole implements ScriptConsole {
    static final NoopScriptConsole INSTANCE = new NoopScriptConsole();
    @Override public void log(String message) {}
    @Override public void warn(String message) {}
    @Override public void debug(String message) {}
    @Override public void info(String message) {}
    @Override public void error(String message) {}
}

class Slf4jScriptConsole implements ScriptConsole {
    private final Logger logger;

    Slf4jScriptConsole(Logger logger) {
        this.logger = logger;
    }

    @Override public void log(String message) { logger.info(message); }
    @Override public void warn(String message) { logger.warn(message); }
    @Override public void debug(String message) { logger.debug(message); }
    @Override public void info(String message) { logger.info(message); }
    @Override public void error(String message) { logger.error(message); }
}

class ErrorsOnlyScriptConsole implements ScriptConsole {
    static final ErrorsOnlyScriptConsole INSTANCE = new ErrorsOnlyScriptConsole();
    @Override public void log(String message) {}
    @Override public void warn(String message) {}
    @Override public void debug(String message) {}
    @Override public void info(String message) {}
    @Override public void error(String message) { System.err.println("[ERROR] " + message); }
}
