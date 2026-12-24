package cn.kycraft.lattice.create.content.train.security;

/**
 * A monitoring host consumes acquisition inputs and drives only its own TCS monitor connection. It
 * does not return executable commands or carry vehicle execution responsibility.
 */
@FunctionalInterface
public interface TrainMonitoringCore {
    /**
     * Consumes an acquisition sample for this host's monitoring logic. A host can submit its
     * result through its own circuit monitor connection.
     *
     * @param input provider snapshot to evaluate
     */
    void accept(TrainSignalProvider.Input input);
}
