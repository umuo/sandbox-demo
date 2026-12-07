package io.github.sandboxdemo.api;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * Immutable, cross-platform sandbox policy.
 *
 * <p>The default read policy exposes only platform runtime paths plus declared readable/writable
 * roots. Callers must opt into broad host reads explicitly.
 */
public final class SandboxPolicy {

    private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(30);
    private static final int DEFAULT_MAX_OUTPUT_BYTES = 4 * 1024 * 1024;
    private static final int MAX_OUTPUT_BYTES = 64 * 1024 * 1024;
    private static final int MAX_PATHS_PER_CATEGORY = 256;
    private static final Duration MAX_TIMEOUT = Duration.ofHours(24);

    private final SandboxResourceLimits resourceLimits;
    private final SandboxIsolationLevel requiredIsolation;
    private final Path workingDirectory;
    private final List<Path> readableRoots;
    private final List<Path> writableRoots;
    private final List<Path> protectedPaths;
    private final NetworkPolicy networkPolicy;
    private final ReadPolicy readPolicy;
    private final DeletionPolicy deletionPolicy;
    private final Duration timeout;
    private final int maxOutputBytes;
    private final boolean allowPathSearch;
    private final OutputLimitAction onOutputLimit;
    private final int maxCombinedOutputBytes;
    private final OutputCallbackMode outputCallbackMode;

    private SandboxPolicy(Builder builder) {
        this.resourceLimits = Objects.requireNonNull(builder.resourceLimits, "resourceLimits");
        this.requiredIsolation =
                Objects.requireNonNull(builder.requiredIsolation, "requiredIsolation");
        this.workingDirectory = normalize(builder.workingDirectory);
        this.readableRoots = immutableNormalized(builder.readableRoots);
        this.writableRoots = immutableNormalized(builder.writableRoots);
        this.protectedPaths = immutableNormalized(builder.protectedPaths);
        this.networkPolicy = Objects.requireNonNull(builder.networkPolicy, "networkPolicy");
        this.readPolicy = Objects.requireNonNull(builder.readPolicy, "readPolicy");
        this.deletionPolicy = Objects.requireNonNull(builder.deletionPolicy, "deletionPolicy");
        this.timeout = Objects.requireNonNull(builder.timeout, "timeout");
        this.maxOutputBytes = builder.maxOutputBytes;
        this.allowPathSearch = builder.allowPathSearch;
        this.onOutputLimit = builder.onOutputLimit;
        this.maxCombinedOutputBytes = builder.maxCombinedOutputBytes;
        this.outputCallbackMode = builder.outputCallbackMode;
        if (maxCombinedOutputBytes < 0 || maxCombinedOutputBytes > 2 * MAX_OUTPUT_BYTES) {
            throw new IllegalArgumentException(
                    "combined output budget must be 0 (disabled) or at most 128 MiB");
        }

        if (timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must be positive");
        }
        if (timeout.compareTo(MAX_TIMEOUT) > 0) {
            throw new IllegalArgumentException("timeout must not exceed " + MAX_TIMEOUT);
        }
        if (maxOutputBytes < 1 || maxOutputBytes > MAX_OUTPUT_BYTES) {
            throw new IllegalArgumentException(
                    "maxOutputBytes must be between 1 and " + MAX_OUTPUT_BYTES);
        }
        boolean workingDirectoryVisible =
                readableRoots.stream().anyMatch(workingDirectory::startsWith)
                        || writableRoots.stream().anyMatch(workingDirectory::startsWith);
        if (readPolicy == ReadPolicy.DECLARED_ONLY && !workingDirectoryVisible) {
            throw new IllegalArgumentException(
                    "workingDirectory must be inside a readable or writable root");
        }
        requirePathLimit("readable roots", readableRoots);
        requirePathLimit("writable roots", writableRoots);
        requirePathLimit("protected paths", protectedPaths);
        for (Path protectedPath : protectedPaths) {
            if (writableRoots.stream().noneMatch(protectedPath::startsWith)) {
                throw new IllegalArgumentException(
                        "protected path must be inside a writable root: " + protectedPath);
            }
        }
    }

    public static Builder builder(Path workingDirectory) {
        return new Builder(workingDirectory);
    }

    /**
     * Cross-platform strict baseline: {@link ReadPolicy#DECLARED_ONLY}, {@link NetworkPolicy#DENY},
     * and a read-only working directory. Backends that cannot enforce strict read or network
     * isolation (such as the setup-free Windows default backend) fail closed at admission.
     */
    public static Builder strict(Path workingDirectory) {
        return new Builder(workingDirectory)
                .readPolicy(ReadPolicy.DECLARED_ONLY)
                .network(NetworkPolicy.DENY)
                .workingDirectoryWritable(false);
    }

    /**
     * Platform-default read and network policies with the working directory restricted to read-only
     * (only declared {@code writableRoot} paths and the SDK-managed private temp directory are
     * writable).
     */
    public static Builder readOnlyWorkspace(Path workingDirectory) {
        return new Builder(workingDirectory).workingDirectoryWritable(false);
    }

    /**
     * Platform-default read and network policies with the working directory writable by default.
     */
    public static Builder writableWorkspace(Path workingDirectory) {
        return new Builder(workingDirectory);
    }

    /**
     * Explicit alias for {@link #builder(Path)} highlighting that read/network defaults follow the
     * current platform ({@code DECLARED_ONLY + DENY} on Linux/macOS; {@code HOST + ALLOW} on
     * Windows).
     */
    public static Builder platformDefaults(Path workingDirectory) {
        return new Builder(workingDirectory);
    }

    /** Copies all settings of this immutable policy into a new mutable {@link Builder}. */
    public Builder toBuilder() {
        return new Builder(this);
    }

    public SandboxResourceLimits resourceLimits() {
        return resourceLimits;
    }

    public SandboxIsolationLevel requiredIsolation() {
        return requiredIsolation;
    }

    /**
     * Minimum required isolation mechanism, or empty when no isolation mechanism is explicitly
     * required.
     */
    public Optional<SandboxIsolationLevel> minimumIsolation() {
        return requiredIsolation == SandboxIsolationLevel.UNKNOWN
                ? Optional.empty()
                : Optional.of(requiredIsolation);
    }

    public Path workingDirectory() {
        return workingDirectory;
    }

    public List<Path> writableRoots() {
        return writableRoots;
    }

    public List<Path> readableRoots() {
        return readableRoots;
    }

    public List<Path> protectedPaths() {
        return protectedPaths;
    }

    public NetworkPolicy networkPolicy() {
        return networkPolicy;
    }

    public ReadPolicy readPolicy() {
        return readPolicy;
    }

    public DeletionPolicy deletionPolicy() {
        return deletionPolicy;
    }

    public Duration timeout() {
        return timeout;
    }

    public int maxOutputBytes() {
        return maxOutputBytes;
    }

    /** Clearer alias for {@link #maxOutputBytes()}: per-stream retained cap for stdout/stderr. */
    public int maxBytesPerStream() {
        return maxOutputBytes;
    }

    /**
     * Whether the outer sandbox launcher may resolve argv[0] through PATH. Disabled by default so a
     * production caller must identify the trusted interpreter or executable explicitly.
     */
    public boolean allowPathSearch() {
        return allowPathSearch;
    }

    private static Path normalize(Path path) {
        return Objects.requireNonNull(path, "path").toAbsolutePath().normalize();
    }

    private static List<Path> immutableNormalized(List<Path> paths) {
        List<Path> result = new ArrayList<>(paths.size());
        for (Path path : paths) {
            Path normalized = normalize(path);
            if (!result.contains(normalized)) {
                result.add(normalized);
            }
        }
        return Collections.unmodifiableList(result);
    }

    private static void requirePathLimit(String description, List<Path> paths) {
        if (paths.size() > MAX_PATHS_PER_CATEGORY) {
            throw new IllegalArgumentException(
                    description + " exceeds limit " + MAX_PATHS_PER_CATEGORY);
        }
    }

    public OutputLimitAction onOutputLimit() {
        return onOutputLimit;
    }

    /** Zero disables the shared stdout/stderr budget; individual budgets always apply. */
    public int maxCombinedOutputBytes() {
        return maxCombinedOutputBytes;
    }

    /** Shared stdout+stderr retained cap, or empty when no combined cap is configured. */
    public OptionalInt maxTotalOutputBytes() {
        return maxCombinedOutputBytes == 0
                ? OptionalInt.empty()
                : OptionalInt.of(maxCombinedOutputBytes);
    }

    public OutputCallbackMode outputCallbackMode() {
        return outputCallbackMode;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof SandboxPolicy)) {
            return false;
        }
        SandboxPolicy that = (SandboxPolicy) other;
        return maxOutputBytes == that.maxOutputBytes
                && allowPathSearch == that.allowPathSearch
                && maxCombinedOutputBytes == that.maxCombinedOutputBytes
                && resourceLimits.equals(that.resourceLimits)
                && requiredIsolation == that.requiredIsolation
                && workingDirectory.equals(that.workingDirectory)
                && readableRoots.equals(that.readableRoots)
                && writableRoots.equals(that.writableRoots)
                && protectedPaths.equals(that.protectedPaths)
                && networkPolicy == that.networkPolicy
                && readPolicy == that.readPolicy
                && deletionPolicy == that.deletionPolicy
                && timeout.equals(that.timeout)
                && onOutputLimit == that.onOutputLimit
                && outputCallbackMode == that.outputCallbackMode;
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                resourceLimits,
                requiredIsolation,
                workingDirectory,
                readableRoots,
                writableRoots,
                protectedPaths,
                networkPolicy,
                readPolicy,
                deletionPolicy,
                timeout,
                maxOutputBytes,
                allowPathSearch,
                onOutputLimit,
                maxCombinedOutputBytes,
                outputCallbackMode);
    }

    public static final class Builder {

        private SandboxResourceLimits resourceLimits = SandboxResourceLimits.none();
        private SandboxIsolationLevel requiredIsolation = SandboxIsolationLevel.UNKNOWN;
        private final Path workingDirectory;
        private final List<Path> readableRoots = new ArrayList<>();
        private final List<Path> writableRoots = new ArrayList<>();
        private final List<Path> protectedPaths = new ArrayList<>();
        private NetworkPolicy networkPolicy = defaultNetworkPolicy();
        private ReadPolicy readPolicy = defaultReadPolicy();
        private DeletionPolicy deletionPolicy = DeletionPolicy.ALLOW;
        private Duration timeout = DEFAULT_TIMEOUT;
        private int maxOutputBytes = DEFAULT_MAX_OUTPUT_BYTES;
        private boolean allowPathSearch;
        private OutputLimitAction onOutputLimit = OutputLimitAction.TRUNCATE;
        private int maxCombinedOutputBytes;
        private OutputCallbackMode outputCallbackMode = OutputCallbackMode.RAW;

        private Builder(Path workingDirectory) {
            this.workingDirectory = Objects.requireNonNull(workingDirectory, "workingDirectory");
            this.readableRoots.add(workingDirectory);
            this.writableRoots.add(workingDirectory);
        }

        private Builder(SandboxPolicy existing) {
            this.resourceLimits = existing.resourceLimits;
            this.requiredIsolation = existing.requiredIsolation;
            this.workingDirectory = existing.workingDirectory;
            this.readableRoots.addAll(existing.readableRoots);
            this.writableRoots.addAll(existing.writableRoots);
            this.protectedPaths.addAll(existing.protectedPaths);
            this.networkPolicy = existing.networkPolicy;
            this.readPolicy = existing.readPolicy;
            this.deletionPolicy = existing.deletionPolicy;
            this.timeout = existing.timeout;
            this.maxOutputBytes = existing.maxOutputBytes;
            this.allowPathSearch = existing.allowPathSearch;
            this.onOutputLimit = existing.onOutputLimit;
            this.maxCombinedOutputBytes = existing.maxCombinedOutputBytes;
            this.outputCallbackMode = existing.outputCallbackMode;
        }

        private static NetworkPolicy defaultNetworkPolicy() {
            return SandboxPlatform.current() == SandboxPlatform.WINDOWS
                    ? NetworkPolicy.ALLOW
                    : NetworkPolicy.DENY;
        }

        private static ReadPolicy defaultReadPolicy() {
            return SandboxPlatform.current() == SandboxPlatform.WINDOWS
                    ? ReadPolicy.HOST
                    : ReadPolicy.DECLARED_ONLY;
        }

        public Builder readableRoot(Path root) {
            readableRoots.add(Objects.requireNonNull(root, "root"));
            return this;
        }

        public Builder writableRoot(Path root) {
            Path required = Objects.requireNonNull(root, "root");
            writableRoots.add(required);
            readableRoots.add(required);
            return this;
        }

        /**
         * Removes the builder's implicit write grant for the working directory. If no narrower
         * writable root is added, the resulting policy is read-only except for the SDK-managed
         * private temporary directory.
         */
        public Builder readOnlyWorkingDirectory() {
            Path normalizedWorkingDirectory = normalize(workingDirectory);
            writableRoots.removeIf(path -> normalize(path).equals(normalizedWorkingDirectory));
            return this;
        }

        /**
         * Explicitly controls whether the working directory itself is writable. Order-safe when
         * switching between writable and read-only workspace modes.
         */
        public Builder workingDirectoryWritable(boolean writable) {
            if (!writable) {
                return readOnlyWorkingDirectory();
            }
            Path normalizedWorkingDirectory = normalize(workingDirectory);
            boolean hasReadable =
                    readableRoots.stream()
                            .anyMatch(path -> normalize(path).equals(normalizedWorkingDirectory));
            if (!hasReadable) {
                readableRoots.add(normalizedWorkingDirectory);
            }
            boolean hasWritable =
                    writableRoots.stream()
                            .anyMatch(path -> normalize(path).equals(normalizedWorkingDirectory));
            if (!hasWritable) {
                writableRoots.add(normalizedWorkingDirectory);
            }
            return this;
        }

        public Builder protect(Path path) {
            protectedPaths.add(Objects.requireNonNull(path, "path"));
            return this;
        }

        public Builder network(NetworkPolicy policy) {
            this.networkPolicy = Objects.requireNonNull(policy, "policy");
            return this;
        }

        public Builder readPolicy(ReadPolicy policy) {
            this.readPolicy = Objects.requireNonNull(policy, "policy");
            return this;
        }

        /**
         * Controls deletion and rename independently from create/in-place-write access. Backends
         * that cannot enforce {@link DeletionPolicy#DENY} reject the request before execution.
         */
        public Builder deletion(DeletionPolicy policy) {
            this.deletionPolicy = Objects.requireNonNull(policy, "policy");
            return this;
        }

        public Builder timeout(Duration timeout) {
            this.timeout = Objects.requireNonNull(timeout, "timeout");
            return this;
        }

        public Builder maxOutputBytes(int maxOutputBytes) {
            this.maxOutputBytes = maxOutputBytes;
            return this;
        }

        /** Clearer alias for {@link #maxOutputBytes(int)}: per-stream cap for stdout/stderr. */
        public Builder maxBytesPerStream(int bytes) {
            return maxOutputBytes(bytes);
        }

        public Builder allowPathSearch(boolean allowPathSearch) {
            this.allowPathSearch = allowPathSearch;
            return this;
        }

        public Builder onOutputLimit(OutputLimitAction action) {
            this.onOutputLimit = Objects.requireNonNull(action, "action");
            return this;
        }

        public Builder maxCombinedOutputBytes(int bytes) {
            if (bytes < 1) {
                throw new IllegalArgumentException("combined output budget must be positive");
            }
            this.maxCombinedOutputBytes = bytes;
            return this;
        }

        /** Clearer alias for {@link #maxCombinedOutputBytes(int)}. */
        public Builder maxTotalOutputBytes(int bytes) {
            return maxCombinedOutputBytes(bytes);
        }

        /** Disables any shared stdout+stderr byte budget (per-stream caps still apply). */
        public Builder unlimitedTotalOutput() {
            this.maxCombinedOutputBytes = 0;
            return this;
        }

        public Builder outputCallbackMode(OutputCallbackMode mode) {
            this.outputCallbackMode = Objects.requireNonNull(mode, "mode");
            return this;
        }

        public Builder resourceLimits(SandboxResourceLimits limits) {
            this.resourceLimits = Objects.requireNonNull(limits, "limits");
            return this;
        }

        /**
         * Sets the required isolation level. Prefer {@link
         * #minimumIsolation(SandboxIsolationLevel)} or {@link #noIsolationRequirement()} to avoid
         * overloading {@link SandboxIsolationLevel#UNKNOWN}.
         */
        public Builder requiredIsolation(SandboxIsolationLevel level) {
            this.requiredIsolation = Objects.requireNonNull(level, "level");
            return this;
        }

        /**
         * Requires an explicit isolation level ({@link SandboxIsolationLevel#UNKNOWN} is rejected).
         */
        public Builder minimumIsolation(SandboxIsolationLevel level) {
            Objects.requireNonNull(level, "level");
            if (level == SandboxIsolationLevel.UNKNOWN) {
                throw new IllegalArgumentException(
                        "minimumIsolation must be an explicit level; use noIsolationRequirement() to clear");
            }
            this.requiredIsolation = level;
            return this;
        }

        /** Clears any explicit minimum isolation requirement. */
        public Builder noIsolationRequirement() {
            this.requiredIsolation = SandboxIsolationLevel.UNKNOWN;
            return this;
        }

        public SandboxPolicy build() {
            return new SandboxPolicy(this);
        }
    }
}
