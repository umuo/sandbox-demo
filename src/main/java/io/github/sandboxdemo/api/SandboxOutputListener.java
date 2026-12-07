package io.github.sandboxdemo.api;

/** Listener for real-time streaming output emitted by processes executed inside the sandbox. */
public interface SandboxOutputListener {

    /**
     * Invoked when a new chunk of raw standard output is received.
     *
     * @param chunk the raw output bytes (guaranteed not null, defensively created per callback)
     */
    default void onStdout(byte[] chunk) {}

    /**
     * Invoked when a new chunk of raw standard error is received.
     *
     * @param chunk the raw error bytes (guaranteed not null, defensively created per callback)
     */
    default void onStderr(byte[] chunk) {}

    /**
     * Convenience callback invoked when standard output is decoded using the request's configured
     * charset (UTF-8 by default, or the configured fixed/auto-detected {@link
     * SandboxOutputCharset}).
     *
     * @param text the decoded string chunk
     */
    default void onStdoutText(String text) {}

    /**
     * Convenience callback invoked when standard error is decoded using the request's configured
     * charset (UTF-8 by default, or the configured fixed/auto-detected {@link
     * SandboxOutputCharset}).
     *
     * @param text the decoded string chunk
     */
    default void onStderrText(String text) {}

    /**
     * Creates a byte-streaming adapter from functional consumers to a {@link
     * SandboxOutputListener}. Null consumers are omitted so text or unused streams incur no extra
     * callback registration.
     */
    static SandboxOutputListener of(
            java.util.function.Consumer<byte[]> stdoutConsumer,
            java.util.function.Consumer<byte[]> stderrConsumer) {
        if (stdoutConsumer != null && stderrConsumer != null) {
            return new SandboxOutputListener() {
                @Override
                public void onStdout(byte[] chunk) {
                    stdoutConsumer.accept(chunk);
                }

                @Override
                public void onStderr(byte[] chunk) {
                    stderrConsumer.accept(chunk);
                }
            };
        }
        if (stdoutConsumer != null) {
            return new SandboxOutputListener() {
                @Override
                public void onStdout(byte[] chunk) {
                    stdoutConsumer.accept(chunk);
                }
            };
        }
        if (stderrConsumer != null) {
            return new SandboxOutputListener() {
                @Override
                public void onStderr(byte[] chunk) {
                    stderrConsumer.accept(chunk);
                }
            };
        }
        return new SandboxOutputListener() {};
    }

    /**
     * Creates a text-streaming adapter from functional consumers to a {@link SandboxOutputListener}
     * without registering byte callbacks.
     */
    static SandboxOutputListener ofText(
            java.util.function.Consumer<String> stdoutTextConsumer,
            java.util.function.Consumer<String> stderrTextConsumer) {
        if (stdoutTextConsumer != null && stderrTextConsumer != null) {
            return new SandboxOutputListener() {
                @Override
                public void onStdoutText(String text) {
                    stdoutTextConsumer.accept(text);
                }

                @Override
                public void onStderrText(String text) {
                    stderrTextConsumer.accept(text);
                }
            };
        }
        if (stdoutTextConsumer != null) {
            return new SandboxOutputListener() {
                @Override
                public void onStdoutText(String text) {
                    stdoutTextConsumer.accept(text);
                }
            };
        }
        if (stderrTextConsumer != null) {
            return new SandboxOutputListener() {
                @Override
                public void onStderrText(String text) {
                    stderrTextConsumer.accept(text);
                }
            };
        }
        return new SandboxOutputListener() {};
    }
}
