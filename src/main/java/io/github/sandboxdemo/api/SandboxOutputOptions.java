package io.github.sandboxdemo.api;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Consumer;

/**
 * Immutable output capture, limit, charset, and streaming callback options.
 *
 * <p>Unset scalar options leave an existing {@link SandboxPolicy} or request default intact when
 * applied to {@link SandboxRequest.Builder#output(SandboxOutputOptions)}.
 */
public final class SandboxOutputOptions {

    private static final int MAX_STREAM_BYTES = 64 * 1024 * 1024;
    private static final int MAX_TOTAL_BYTES = 2 * MAX_STREAM_BYTES;

    private final Integer maxBytesPerStream;
    private final Integer maxTotalBytes;
    private final OutputLimitAction onLimit;
    private final OutputCallbackMode callbackMode;
    private final SandboxOutputCharset stdoutCharset;
    private final SandboxOutputCharset stderrCharset;
    private final List<Consumer<byte[]>> stdoutConsumers;
    private final List<Consumer<byte[]>> stderrConsumers;
    private final List<Consumer<String>> stdoutTextConsumers;
    private final List<Consumer<String>> stderrTextConsumers;
    private final List<SandboxOutputListener> listeners;

    private SandboxOutputOptions(Builder builder) {
        this.maxBytesPerStream = builder.maxBytesPerStream;
        this.maxTotalBytes = builder.maxTotalBytes;
        this.onLimit = builder.onLimit;
        this.callbackMode = builder.callbackMode;
        this.stdoutCharset = builder.stdoutCharset;
        this.stderrCharset = builder.stderrCharset;
        this.stdoutConsumers =
                Collections.unmodifiableList(new ArrayList<>(builder.stdoutConsumers));
        this.stderrConsumers =
                Collections.unmodifiableList(new ArrayList<>(builder.stderrConsumers));
        this.stdoutTextConsumers =
                Collections.unmodifiableList(new ArrayList<>(builder.stdoutTextConsumers));
        this.stderrTextConsumers =
                Collections.unmodifiableList(new ArrayList<>(builder.stderrTextConsumers));
        this.listeners = Collections.unmodifiableList(new ArrayList<>(builder.listeners));
    }

    public static Builder builder() {
        return new Builder();
    }

    public OptionalInt maxBytesPerStream() {
        return maxBytesPerStream == null ? OptionalInt.empty() : OptionalInt.of(maxBytesPerStream);
    }

    /** Positive shared stdout+stderr byte budget when explicitly configured. */
    public OptionalInt maxTotalBytes() {
        return maxTotalBytes == null || maxTotalBytes == 0
                ? OptionalInt.empty()
                : OptionalInt.of(maxTotalBytes);
    }

    /** Whether this options instance explicitly clears any combined stdout+stderr byte budget. */
    public boolean unlimitedTotalBytes() {
        return maxTotalBytes != null && maxTotalBytes == 0;
    }

    public Optional<OutputLimitAction> onLimit() {
        return Optional.ofNullable(onLimit);
    }

    public Optional<OutputCallbackMode> callbackMode() {
        return Optional.ofNullable(callbackMode);
    }

    public Optional<SandboxOutputCharset> stdoutCharset() {
        return Optional.ofNullable(stdoutCharset);
    }

    public Optional<SandboxOutputCharset> stderrCharset() {
        return Optional.ofNullable(stderrCharset);
    }

    public List<Consumer<byte[]>> stdoutConsumers() {
        return stdoutConsumers;
    }

    public List<Consumer<byte[]>> stderrConsumers() {
        return stderrConsumers;
    }

    public List<Consumer<String>> stdoutTextConsumers() {
        return stdoutTextConsumers;
    }

    public List<Consumer<String>> stderrTextConsumers() {
        return stderrTextConsumers;
    }

    public List<SandboxOutputListener> listeners() {
        return listeners;
    }

    public static final class Builder {

        private Integer maxBytesPerStream;
        private Integer maxTotalBytes;
        private OutputLimitAction onLimit;
        private OutputCallbackMode callbackMode;
        private SandboxOutputCharset stdoutCharset;
        private SandboxOutputCharset stderrCharset;
        private final List<Consumer<byte[]>> stdoutConsumers = new ArrayList<>();
        private final List<Consumer<byte[]>> stderrConsumers = new ArrayList<>();
        private final List<Consumer<String>> stdoutTextConsumers = new ArrayList<>();
        private final List<Consumer<String>> stderrTextConsumers = new ArrayList<>();
        private final List<SandboxOutputListener> listeners = new ArrayList<>();

        private Builder() {}

        public Builder maxBytesPerStream(int bytes) {
            if (bytes < 1 || bytes > MAX_STREAM_BYTES) {
                throw new IllegalArgumentException(
                        "maxBytesPerStream must be between 1 and " + MAX_STREAM_BYTES);
            }
            this.maxBytesPerStream = bytes;
            return this;
        }

        public Builder maxTotalBytes(int bytes) {
            if (bytes < 1 || bytes > MAX_TOTAL_BYTES) {
                throw new IllegalArgumentException(
                        "maxTotalBytes must be between 1 and " + MAX_TOTAL_BYTES);
            }
            this.maxTotalBytes = bytes;
            return this;
        }

        public Builder unlimitedTotalBytes() {
            this.maxTotalBytes = 0;
            return this;
        }

        public Builder onLimit(OutputLimitAction action) {
            this.onLimit = Objects.requireNonNull(action, "action");
            return this;
        }

        public Builder callbackMode(OutputCallbackMode mode) {
            this.callbackMode = Objects.requireNonNull(mode, "mode");
            return this;
        }

        public Builder charset(SandboxOutputCharset charset) {
            Objects.requireNonNull(charset, "charset");
            this.stdoutCharset = charset;
            this.stderrCharset = charset;
            return this;
        }

        public Builder stdoutCharset(SandboxOutputCharset charset) {
            this.stdoutCharset = Objects.requireNonNull(charset, "charset");
            return this;
        }

        public Builder stderrCharset(SandboxOutputCharset charset) {
            this.stderrCharset = Objects.requireNonNull(charset, "charset");
            return this;
        }

        public Builder addStdoutConsumer(Consumer<byte[]> consumer) {
            this.stdoutConsumers.add(Objects.requireNonNull(consumer, "consumer"));
            return this;
        }

        public Builder addStderrConsumer(Consumer<byte[]> consumer) {
            this.stderrConsumers.add(Objects.requireNonNull(consumer, "consumer"));
            return this;
        }

        public Builder addStdoutTextConsumer(Consumer<String> consumer) {
            this.stdoutTextConsumers.add(Objects.requireNonNull(consumer, "consumer"));
            return this;
        }

        public Builder addStderrTextConsumer(Consumer<String> consumer) {
            this.stderrTextConsumers.add(Objects.requireNonNull(consumer, "consumer"));
            return this;
        }

        public Builder addListener(SandboxOutputListener listener) {
            this.listeners.add(Objects.requireNonNull(listener, "listener"));
            return this;
        }

        public SandboxOutputOptions build() {
            return new SandboxOutputOptions(this);
        }
    }
}
