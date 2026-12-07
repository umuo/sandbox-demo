package io.github.sandboxdemo.api;

import io.github.sandboxdemo.core.OutputCharsetDetector;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;

/** One command execution request and its explicitly supplied environment. */
public final class SandboxRequest {

    private static final int MAX_ENVIRONMENT_ENTRIES = 512;
    private static final int MAX_ENVIRONMENT_CHARACTERS = 30_000;
    private static final int MAX_STANDARD_INPUT_BYTES = 8 * 1024 * 1024;
    private static final Set<String> RESERVED_VARIABLES =
            Collections.unmodifiableSet(
                    new java.util.HashSet<>(
                            Arrays.asList(
                                    "TEMP",
                                    "TMP",
                                    "TMPDIR",
                                    "HOME",
                                    "USERPROFILE",
                                    "XDG_CACHE_HOME")));

    private final SandboxEnvironment executionEnvironment;
    private final Path privateTempParent;
    private final SandboxPolicy policy;
    private final CommandSpec command;
    private final Map<String, String> environment;
    private final byte[] standardInput;
    private final Consumer<byte[]> stdoutConsumer;
    private final Consumer<byte[]> stderrConsumer;
    private final Consumer<String> stdoutTextConsumer;
    private final Consumer<String> stderrTextConsumer;
    private final Charset stdoutCharset;
    private final Charset stderrCharset;
    private final boolean stdoutCharsetAuto;
    private final boolean stderrCharsetAuto;

    public SandboxRequest(
            SandboxPolicy policy,
            CommandSpec command,
            Map<String, String> environment,
            byte[] standardInput,
            Consumer<byte[]> stdoutConsumer,
            Consumer<byte[]> stderrConsumer) {
        this(
                policy,
                command,
                environment,
                standardInput,
                stdoutConsumer,
                stderrConsumer,
                null,
                null,
                StandardCharsets.UTF_8,
                StandardCharsets.UTF_8,
                false,
                false);
    }

    private SandboxRequest(
            SandboxPolicy policy,
            CommandSpec command,
            Map<String, String> environment,
            byte[] standardInput,
            Consumer<byte[]> stdoutConsumer,
            Consumer<byte[]> stderrConsumer,
            Consumer<String> stdoutTextConsumer,
            Consumer<String> stderrTextConsumer,
            Charset stdoutCharset,
            Charset stderrCharset,
            boolean stdoutCharsetAuto,
            boolean stderrCharsetAuto) {
        this(
                policy,
                command,
                environment,
                standardInput,
                stdoutConsumer,
                stderrConsumer,
                stdoutTextConsumer,
                stderrTextConsumer,
                stdoutCharset,
                stderrCharset,
                stdoutCharsetAuto,
                stderrCharsetAuto,
                SandboxEnvironment.defaultAllowlist(),
                null);
    }

    private SandboxRequest(
            SandboxPolicy policy,
            CommandSpec command,
            Map<String, String> environment,
            byte[] standardInput,
            Consumer<byte[]> stdoutConsumer,
            Consumer<byte[]> stderrConsumer,
            Consumer<String> stdoutTextConsumer,
            Consumer<String> stderrTextConsumer,
            Charset stdoutCharset,
            Charset stderrCharset,
            boolean stdoutCharsetAuto,
            boolean stderrCharsetAuto,
            SandboxEnvironment executionEnvironment,
            Path privateTempParent) {
        this.executionEnvironment =
                Objects.requireNonNull(executionEnvironment, "executionEnvironment");
        this.privateTempParent = privateTempParent;
        this.policy = Objects.requireNonNull(policy, "policy");
        this.command = Objects.requireNonNull(command, "command");
        Map<String, String> copiedEnvironment =
                Collections.unmodifiableMap(
                        new LinkedHashMap<>(Objects.requireNonNull(environment, "environment")));
        byte[] copiedStandardInput =
                Arrays.copyOf(
                        Objects.requireNonNull(standardInput, "standardInput"),
                        standardInput.length);
        copiedEnvironment.forEach(SandboxRequest::validateEnvironmentEntry);
        validateEnvironment(copiedEnvironment);
        if (copiedStandardInput.length > MAX_STANDARD_INPUT_BYTES) {
            throw new IllegalArgumentException(
                    "standardInput exceeds limit " + MAX_STANDARD_INPUT_BYTES);
        }
        this.environment = copiedEnvironment;
        this.standardInput = copiedStandardInput;
        this.stdoutConsumer = stdoutConsumer;
        this.stderrConsumer = stderrConsumer;
        this.stdoutTextConsumer = stdoutTextConsumer;
        this.stderrTextConsumer = stderrTextConsumer;
        this.stdoutCharset = Objects.requireNonNull(stdoutCharset, "stdoutCharset");
        this.stderrCharset = Objects.requireNonNull(stderrCharset, "stderrCharset");
        this.stdoutCharsetAuto = stdoutCharsetAuto;
        this.stderrCharsetAuto = stderrCharsetAuto;
    }

    public SandboxRequest(
            SandboxPolicy policy,
            CommandSpec command,
            Map<String, String> environment,
            byte[] standardInput) {
        this(policy, command, environment, standardInput, null, null);
    }

    public SandboxRequest(
            SandboxPolicy policy, CommandSpec command, Map<String, String> environment) {
        this(policy, command, environment, new byte[0], null, null);
    }

    public static SandboxRequest of(SandboxPolicy policy, CommandSpec command) {
        return new SandboxRequest(policy, command, Collections.emptyMap(), new byte[0], null, null);
    }

    public SandboxEnvironment executionEnvironment() {
        return executionEnvironment;
    }

    /** 每次执行仍创建独立随机目录；此处只指定宿主可信父目录。 */
    public java.util.Optional<Path> privateTempParent() {
        return java.util.Optional.ofNullable(privateTempParent);
    }

    public SandboxPolicy policy() {
        return policy;
    }

    public CommandSpec command() {
        return command;
    }

    public Map<String, String> environment() {
        return environment;
    }

    public byte[] standardInput() {
        return Arrays.copyOf(standardInput, standardInput.length);
    }

    public Consumer<byte[]> stdoutConsumer() {
        return stdoutConsumer;
    }

    public Consumer<byte[]> stderrConsumer() {
        return stderrConsumer;
    }

    public Consumer<String> stdoutTextConsumer() {
        return stdoutTextConsumer;
    }

    public Consumer<String> stderrTextConsumer() {
        return stderrTextConsumer;
    }

    /** Charset used directly, or as the fallback when stdout auto-detection is enabled. */
    public Charset stdoutCharset() {
        return stdoutCharset;
    }

    /** Charset used directly, or as the fallback when stderr auto-detection is enabled. */
    public Charset stderrCharset() {
        return stderrCharset;
    }

    public boolean stdoutCharsetAuto() {
        return stdoutCharsetAuto;
    }

    public boolean stderrCharsetAuto() {
        return stderrCharsetAuto;
    }

    /** Structured stdout decoding configuration. */
    public SandboxOutputCharset stdoutOutputCharset() {
        return stdoutCharsetAuto
                ? SandboxOutputCharset.autoDetect(stdoutCharset)
                : SandboxOutputCharset.fixed(stdoutCharset);
    }

    /** Structured stderr decoding configuration. */
    public SandboxOutputCharset stderrOutputCharset() {
        return stderrCharsetAuto
                ? SandboxOutputCharset.autoDetect(stderrCharset)
                : SandboxOutputCharset.fixed(stderrCharset);
    }

    /** Starts an Agent-friendly builder without inserting a shell implicitly. */
    public static Builder builder(Path workingDirectory, String executable) {
        return new Builder(workingDirectory, new CommandSpec(executable, Collections.emptyList()));
    }

    /** Starts an Agent-friendly builder from an existing command specification. */
    public static Builder builder(Path workingDirectory, CommandSpec command) {
        return new Builder(workingDirectory, command);
    }

    /**
     * Starts a request builder from a reusable {@link SandboxPolicy}, allowing per-request
     * environment, stdin, output options, callbacks, and overrides without mutating the source
     * policy.
     */
    public static Builder builder(SandboxPolicy policy, CommandSpec command) {
        return new Builder(policy, command);
    }

    /** Starts a request builder from a reusable {@link SandboxPolicy} and executable path. */
    public static Builder builder(SandboxPolicy policy, String executable) {
        return new Builder(policy, new CommandSpec(executable, Collections.emptyList()));
    }

    private static void validateEnvironmentEntry(String name, String value) {
        if (name == null
                || io.github.sandboxdemo.core.Java8.isBlank(name)
                || name.indexOf('=') >= 0
                || name.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("invalid environment variable name: " + name);
        }
        if (value == null || value.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("invalid environment variable value for: " + name);
        }
        if (RESERVED_VARIABLES.contains(name.toUpperCase(java.util.Locale.ROOT))) {
            throw new IllegalArgumentException(
                    "environment variable is controlled by the sandbox: " + name);
        }
    }

    private static void validateEnvironment(Map<String, String> environment) {
        if (environment.size() > MAX_ENVIRONMENT_ENTRIES) {
            throw new IllegalArgumentException("too many environment variables");
        }
        long characters = 0;
        Set<String> caseInsensitiveNames = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (Map.Entry<String, String> entry : environment.entrySet()) {
            if (!caseInsensitiveNames.add(entry.getKey())) {
                throw new IllegalArgumentException(
                        "duplicate case-insensitive environment variable: " + entry.getKey());
            }
            characters += entry.getKey().length() + entry.getValue().length() + 2L;
        }
        if (characters > MAX_ENVIRONMENT_CHARACTERS) {
            throw new IllegalArgumentException(
                    "environment exceeds the cross-platform character limit: " + characters);
        }
    }

    /** Fluent builder that combines command, policy and explicit environment configuration. */
    public static final class Builder {

        private SandboxEnvironment executionEnvironment = SandboxEnvironment.defaultAllowlist();
        private Path privateTempParent;
        private final SandboxPolicy.Builder policy;
        private final String executable;
        private final List<String> arguments;
        private final Map<String, String> environment = new LinkedHashMap<>();
        private byte[] standardInput = new byte[0];
        private Consumer<byte[]> stdoutConsumer;
        private Consumer<byte[]> stderrConsumer;
        private Consumer<String> stdoutTextConsumer;
        private Consumer<String> stderrTextConsumer;
        private Charset stdoutCharset = StandardCharsets.UTF_8;
        private Charset stderrCharset = StandardCharsets.UTF_8;
        private boolean stdoutCharsetAuto;
        private boolean stderrCharsetAuto;

        private Builder(Path workingDirectory, CommandSpec command) {
            this.policy = SandboxPolicy.builder(workingDirectory);
            this.executable = Objects.requireNonNull(command, "command").executable();
            this.arguments = new ArrayList<>(command.arguments());
        }

        private Builder(SandboxPolicy policy, CommandSpec command) {
            this.policy = Objects.requireNonNull(policy, "policy").toBuilder();
            this.executable = Objects.requireNonNull(command, "command").executable();
            this.arguments = new ArrayList<>(command.arguments());
        }

        public Builder argument(String argument) {
            arguments.add(Objects.requireNonNull(argument, "argument"));
            return this;
        }

        public Builder arguments(String... arguments) {
            return arguments(Arrays.asList(arguments));
        }

        public Builder arguments(List<String> arguments) {
            this.arguments.addAll(Objects.requireNonNull(arguments, "arguments"));
            return this;
        }

        public Builder executionEnvironment(SandboxEnvironment configuration) {
            this.executionEnvironment = Objects.requireNonNull(configuration, "configuration");
            return this;
        }

        /** Clearer alias for {@link #executionEnvironment(SandboxEnvironment)}. */
        public Builder environmentPolicy(SandboxEnvironment configuration) {
            return executionEnvironment(configuration);
        }

        /**
         * Enables strict environment mode using only the given fixed host toolchain directories.
         */
        public Builder strictEnvironment(Path... toolDirectories) {
            return executionEnvironment(SandboxEnvironment.strict(toolDirectories));
        }

        /**
         * Convenience helper for strict environment mode: allowlists {@code name} in the active
         * strict {@link SandboxEnvironment} and sets its value in a single call.
         *
         * @throws IllegalStateException if strict environment mode has not been enabled first
         */
        public Builder allowEnvironmentVariable(String name, String value) {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(value, "value");
            if (!executionEnvironment.isStrict()) {
                throw new IllegalStateException(
                        "allowEnvironmentVariable requires a strict SandboxEnvironment");
            }
            this.executionEnvironment = executionEnvironment.allowVariable(name);
            this.environment.put(name, value);
            return this;
        }

        public Builder privateTempParent(Path parent) {
            this.privateTempParent =
                    Objects.requireNonNull(parent, "parent").toAbsolutePath().normalize();
            return this;
        }

        public Builder environment(String name, String value) {
            environment.put(
                    Objects.requireNonNull(name, "name"), Objects.requireNonNull(value, "value"));
            return this;
        }

        public Builder environment(Map<String, String> environment) {
            this.environment.putAll(Objects.requireNonNull(environment, "environment"));
            return this;
        }

        /** Supplies bounded, one-shot standard input and closes stdin after writing it. */
        public Builder standardInput(byte[] standardInput) {
            this.standardInput =
                    java.util.Arrays.copyOf(
                            Objects.requireNonNull(standardInput, "standardInput"),
                            standardInput.length);
            return this;
        }

        /** UTF-8 convenience form of {@link #standardInput(byte[])}. */
        public Builder standardInputUtf8(String standardInput) {
            return standardInput(
                    Objects.requireNonNull(standardInput, "standardInput")
                            .getBytes(StandardCharsets.UTF_8));
        }

        /**
         * Registers a real-time consumer for raw standard output bytes. Prefer {@link
         * #addStdoutConsumer(Consumer)} to make additive registration explicit.
         */
        public Builder stdoutConsumer(Consumer<byte[]> stdoutConsumer) {
            return addStdoutConsumer(stdoutConsumer);
        }

        /** Appends a real-time consumer for raw standard output bytes. */
        public Builder addStdoutConsumer(Consumer<byte[]> stdoutConsumer) {
            Objects.requireNonNull(stdoutConsumer, "stdoutConsumer");
            this.stdoutConsumer = combineByteConsumers(this.stdoutConsumer, stdoutConsumer);
            return this;
        }

        /**
         * Registers a real-time consumer for raw standard error bytes. Prefer {@link
         * #addStderrConsumer(Consumer)} to make additive registration explicit.
         */
        public Builder stderrConsumer(Consumer<byte[]> stderrConsumer) {
            return addStderrConsumer(stderrConsumer);
        }

        /** Appends a real-time consumer for raw standard error bytes. */
        public Builder addStderrConsumer(Consumer<byte[]> stderrConsumer) {
            Objects.requireNonNull(stderrConsumer, "stderrConsumer");
            this.stderrConsumer = combineByteConsumers(this.stderrConsumer, stderrConsumer);
            return this;
        }

        /**
         * Registers a real-time stdout text consumer (UTF-8 unless configured otherwise). Prefer
         * {@link #addStdoutTextConsumer(Consumer)} to make additive registration explicit.
         */
        public Builder stdoutTextConsumer(Consumer<String> stdoutTextConsumer) {
            return addStdoutTextConsumer(stdoutTextConsumer);
        }

        /** Appends a real-time stdout text consumer. */
        public Builder addStdoutTextConsumer(Consumer<String> stdoutTextConsumer) {
            Objects.requireNonNull(stdoutTextConsumer, "stdoutTextConsumer");
            this.stdoutTextConsumer = combineConsumers(this.stdoutTextConsumer, stdoutTextConsumer);
            return this;
        }

        /**
         * Registers a real-time stderr text consumer (UTF-8 unless configured otherwise). Prefer
         * {@link #addStderrTextConsumer(Consumer)} to make additive registration explicit.
         */
        public Builder stderrTextConsumer(Consumer<String> stderrTextConsumer) {
            return addStderrTextConsumer(stderrTextConsumer);
        }

        /** Appends a real-time stderr text consumer. */
        public Builder addStderrTextConsumer(Consumer<String> stderrTextConsumer) {
            Objects.requireNonNull(stderrTextConsumer, "stderrTextConsumer");
            this.stderrTextConsumer = combineConsumers(this.stderrTextConsumer, stderrTextConsumer);
            return this;
        }

        /** Sets the structured decoding charset for both stdout and stderr text callbacks. */
        public Builder outputCharset(SandboxOutputCharset charset) {
            Objects.requireNonNull(charset, "charset");
            return stdoutCharset(charset).stderrCharset(charset);
        }

        /** Sets the structured decoding charset for stdout text callbacks. */
        public Builder stdoutCharset(SandboxOutputCharset charset) {
            Objects.requireNonNull(charset, "charset");
            this.stdoutCharset = charset.effectiveCharset();
            this.stdoutCharsetAuto = charset.isAutoDetect();
            return this;
        }

        /** Sets the structured decoding charset for stderr text callbacks. */
        public Builder stderrCharset(SandboxOutputCharset charset) {
            Objects.requireNonNull(charset, "charset");
            this.stderrCharset = charset.effectiveCharset();
            this.stderrCharsetAuto = charset.isAutoDetect();
            return this;
        }

        /** Uses one explicit charset for both stdout and stderr text callbacks. */
        public Builder outputCharset(Charset charset) {
            return stdoutCharset(charset).stderrCharset(charset);
        }

        /** Uses an explicit charset for stdout text callbacks. */
        public Builder stdoutCharset(Charset charset) {
            this.stdoutCharset = Objects.requireNonNull(charset, "charset");
            this.stdoutCharsetAuto = false;
            return this;
        }

        /** Uses an explicit charset for stderr text callbacks. */
        public Builder stderrCharset(Charset charset) {
            this.stderrCharset = Objects.requireNonNull(charset, "charset");
            this.stderrCharsetAuto = false;
            return this;
        }

        /** Auto-detects both text streams and falls back to the platform output charset. */
        public Builder outputCharsetAuto() {
            Charset fallback = OutputCharsetDetector.platformFallbackCharset();
            return outputCharsetAuto(fallback);
        }

        /** Auto-detects both text streams with an explicit legacy-encoding fallback. */
        public Builder outputCharsetAuto(Charset fallback) {
            stdoutCharsetAuto(fallback);
            stderrCharsetAuto(fallback);
            return this;
        }

        public Builder stdoutCharsetAuto() {
            return stdoutCharsetAuto(OutputCharsetDetector.platformFallbackCharset());
        }

        public Builder stdoutCharsetAuto(Charset fallback) {
            this.stdoutCharset = Objects.requireNonNull(fallback, "fallback");
            this.stdoutCharsetAuto = true;
            return this;
        }

        public Builder stderrCharsetAuto() {
            return stderrCharsetAuto(OutputCharsetDetector.platformFallbackCharset());
        }

        public Builder stderrCharsetAuto(Charset fallback) {
            this.stderrCharset = Objects.requireNonNull(fallback, "fallback");
            this.stderrCharsetAuto = true;
            return this;
        }

        /**
         * Applies structured output limits, charset, and streaming callbacks; unset options
         * preserve existing policy/request defaults.
         */
        public Builder output(SandboxOutputOptions options) {
            Objects.requireNonNull(options, "options");
            options.maxBytesPerStream().ifPresent(this::maxBytesPerStream);
            if (options.unlimitedTotalBytes()) {
                unlimitedTotalOutput();
            } else {
                options.maxTotalBytes().ifPresent(this::maxTotalOutputBytes);
            }
            options.onLimit().ifPresent(this::onOutputLimit);
            options.callbackMode().ifPresent(this::outputCallbackMode);
            options.stdoutCharset().ifPresent(this::stdoutCharset);
            options.stderrCharset().ifPresent(this::stderrCharset);
            options.stdoutConsumers().forEach(this::addStdoutConsumer);
            options.stderrConsumers().forEach(this::addStderrConsumer);
            options.stdoutTextConsumers().forEach(this::addStdoutTextConsumer);
            options.stderrTextConsumers().forEach(this::addStderrTextConsumer);
            options.listeners().forEach(this::addOutputListener);
            return this;
        }

        /** Configures structured output options using an inline builder customizer. */
        public Builder output(Consumer<SandboxOutputOptions.Builder> customizer) {
            Objects.requireNonNull(customizer, "customizer");
            SandboxOutputOptions.Builder builder = SandboxOutputOptions.builder();
            customizer.accept(builder);
            return output(builder.build());
        }

        /**
         * Registers a structured {@link SandboxOutputListener} for stdout and stderr streaming.
         * Only overridden listener methods are attached so unused streams avoid extra copying or
         * text decoding. Prefer {@link #addOutputListener(SandboxOutputListener)} to make additive
         * registration explicit.
         */
        public Builder outputListener(SandboxOutputListener listener) {
            return addOutputListener(listener);
        }

        /** Appends a {@link SandboxOutputListener}, registering only its overridden callbacks. */
        public Builder addOutputListener(SandboxOutputListener listener) {
            Objects.requireNonNull(listener, "listener");
            if (overridesListenerMethod(listener, "onStdout", byte[].class)) {
                addStdoutConsumer(listener::onStdout);
            }
            if (overridesListenerMethod(listener, "onStdoutText", String.class)) {
                addStdoutTextConsumer(listener::onStdoutText);
            }
            if (overridesListenerMethod(listener, "onStderr", byte[].class)) {
                addStderrConsumer(listener::onStderr);
            }
            if (overridesListenerMethod(listener, "onStderrText", String.class)) {
                addStderrTextConsumer(listener::onStderrText);
            }
            return this;
        }

        private static boolean overridesListenerMethod(
                SandboxOutputListener listener, String methodName, Class<?> parameterType) {
            try {
                return listener.getClass().getMethod(methodName, parameterType).getDeclaringClass()
                        != SandboxOutputListener.class;
            } catch (ReflectiveOperationException | SecurityException ignored) {
                return true;
            }
        }

        private static Consumer<byte[]> combineByteConsumers(
                Consumer<byte[]> existing, Consumer<byte[]> additional) {
            if (existing == null) {
                return additional;
            }
            java.util.List<Consumer<byte[]>> consumers = new java.util.ArrayList<>();
            if (existing instanceof ByteConsumers) {
                consumers.addAll(((ByteConsumers) existing).consumers);
            } else {
                consumers.add(existing);
            }
            consumers.add(additional);
            return new ByteConsumers(consumers);
        }

        /** Flat immutable registration snapshot; each byte observer owns an independent copy. */
        private static final class ByteConsumers implements Consumer<byte[]> {
            private final java.util.List<Consumer<byte[]>> consumers;

            private ByteConsumers(java.util.List<Consumer<byte[]>> consumers) {
                this.consumers = java.util.Collections.unmodifiableList(consumers);
            }

            @Override
            public void accept(byte[] value) {
                for (Consumer<byte[]> consumer : consumers) {
                    acceptIgnoringFailure(consumer, Arrays.copyOf(value, value.length));
                }
            }
        }

        private static <T> Consumer<T> combineConsumers(
                Consumer<T> existing, Consumer<T> additional) {
            if (existing == null) {
                return additional;
            }
            return value -> {
                acceptIgnoringFailure(existing, value);
                acceptIgnoringFailure(additional, value);
            };
        }

        private static <T> void acceptIgnoringFailure(Consumer<T> consumer, T value) {
            try {
                consumer.accept(value);
            } catch (Throwable ignored) {
                // One callback must not suppress later callbacks or process supervision.
            }
        }

        public Builder readableRoot(Path root) {
            policy.readableRoot(root);
            return this;
        }

        public Builder writableRoot(Path root) {
            policy.writableRoot(root);
            return this;
        }

        /** Removes the implicit write grant for the working directory. */
        public Builder readOnlyWorkingDirectory() {
            policy.readOnlyWorkingDirectory();
            return this;
        }

        /** Explicitly controls whether the working directory itself is writable. */
        public Builder workingDirectoryWritable(boolean writable) {
            policy.workingDirectoryWritable(writable);
            return this;
        }

        public Builder protect(Path path) {
            policy.protect(path);
            return this;
        }

        public Builder network(NetworkPolicy networkPolicy) {
            policy.network(networkPolicy);
            return this;
        }

        public Builder readPolicy(ReadPolicy readPolicy) {
            policy.readPolicy(readPolicy);
            return this;
        }

        public Builder deletion(DeletionPolicy deletionPolicy) {
            policy.deletion(deletionPolicy);
            return this;
        }

        public Builder resourceLimits(SandboxResourceLimits limits) {
            policy.resourceLimits(limits);
            return this;
        }

        public Builder requiredIsolation(SandboxIsolationLevel level) {
            policy.requiredIsolation(level);
            return this;
        }

        /** Requires an explicit minimum isolation level ({@code UNKNOWN} is rejected). */
        public Builder minimumIsolation(SandboxIsolationLevel level) {
            policy.minimumIsolation(level);
            return this;
        }

        /** Clears any explicit minimum isolation requirement. */
        public Builder noIsolationRequirement() {
            policy.noIsolationRequirement();
            return this;
        }

        public Builder timeout(Duration timeout) {
            policy.timeout(timeout);
            return this;
        }

        public Builder onOutputLimit(OutputLimitAction action) {
            policy.onOutputLimit(action);
            return this;
        }

        public Builder maxCombinedOutputBytes(int bytes) {
            policy.maxCombinedOutputBytes(bytes);
            return this;
        }

        /** Clearer alias for {@link #maxCombinedOutputBytes(int)}. */
        public Builder maxTotalOutputBytes(int bytes) {
            policy.maxTotalOutputBytes(bytes);
            return this;
        }

        /** Disables any shared stdout+stderr byte budget (per-stream caps still apply). */
        public Builder unlimitedTotalOutput() {
            policy.unlimitedTotalOutput();
            return this;
        }

        public Builder outputCallbackMode(OutputCallbackMode mode) {
            policy.outputCallbackMode(mode);
            return this;
        }

        public Builder maxOutputBytes(int maxOutputBytes) {
            policy.maxOutputBytes(maxOutputBytes);
            return this;
        }

        /** Clearer alias for {@link #maxOutputBytes(int)}. */
        public Builder maxBytesPerStream(int bytes) {
            policy.maxBytesPerStream(bytes);
            return this;
        }

        public Builder allowPathSearch(boolean allowPathSearch) {
            policy.allowPathSearch(allowPathSearch);
            return this;
        }

        public SandboxRequest build() {
            return new SandboxRequest(
                    policy.build(),
                    new CommandSpec(executable, arguments),
                    environment,
                    standardInput,
                    stdoutConsumer,
                    stderrConsumer,
                    stdoutTextConsumer,
                    stderrTextConsumer,
                    stdoutCharset,
                    stderrCharset,
                    stdoutCharsetAuto,
                    stderrCharsetAuto,
                    executionEnvironment,
                    privateTempParent);
        }
    }

    /**
     * Compares immutable request configuration fields (policy, command, environment, stdin, and
     * output decoding settings). Registered callback instances are not compared for equality.
     */
    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof SandboxRequest)) {
            return false;
        }
        SandboxRequest that = (SandboxRequest) other;
        return executionEnvironment.equals(that.executionEnvironment)
                && Objects.equals(privateTempParent, that.privateTempParent)
                && policy.equals(that.policy)
                && command.equals(that.command)
                && environment.equals(that.environment)
                && Arrays.equals(standardInput, that.standardInput)
                && stdoutCharset.equals(that.stdoutCharset)
                && stderrCharset.equals(that.stderrCharset)
                && stdoutCharsetAuto == that.stdoutCharsetAuto
                && stderrCharsetAuto == that.stderrCharsetAuto;
    }

    @Override
    public int hashCode() {
        int result =
                Objects.hash(
                        executionEnvironment,
                        privateTempParent,
                        policy,
                        command,
                        environment,
                        stdoutCharset,
                        stderrCharset,
                        stdoutCharsetAuto,
                        stderrCharsetAuto);
        return 31 * result + Arrays.hashCode(standardInput);
    }

    @Override
    public String toString() {
        return "SandboxRequest[policy="
                + policy
                + ", command="
                + command
                + ", environmentEntries="
                + environment.size()
                + ", standardInputBytes="
                + standardInput.length
                + "]";
    }
}
