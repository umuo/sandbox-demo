package io.github.sandboxdemo.api;

import io.github.sandboxdemo.core.OutputCharsetDetector;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable text decoding configuration for streaming sandbox output callbacks.
 *
 * <p>Distinguishes explicitly between a fixed charset and automatic BOM/UTF-8 detection with a
 * fallback charset.
 */
public final class SandboxOutputCharset {

    private static final SandboxOutputCharset UTF_8 =
            new SandboxOutputCharset(StandardCharsets.UTF_8, false);

    private final Charset charset;
    private final boolean autoDetect;

    private SandboxOutputCharset(Charset charset, boolean autoDetect) {
        this.charset = Objects.requireNonNull(charset, "charset");
        this.autoDetect = autoDetect;
    }

    /** Fixed UTF-8 decoding. */
    public static SandboxOutputCharset utf8() {
        return UTF_8;
    }

    /** Fixed explicit charset decoding without BOM/encoding auto-detection. */
    public static SandboxOutputCharset fixed(Charset charset) {
        Objects.requireNonNull(charset, "charset");
        if (StandardCharsets.UTF_8.equals(charset)) {
            return UTF_8;
        }
        return new SandboxOutputCharset(charset, false);
    }

    /** Automatic BOM/UTF-8 detection falling back to the current platform output charset. */
    public static SandboxOutputCharset autoDetect() {
        return new SandboxOutputCharset(OutputCharsetDetector.platformFallbackCharset(), true);
    }

    /** Automatic BOM/UTF-8 detection falling back to the given legacy charset. */
    public static SandboxOutputCharset autoDetect(Charset fallback) {
        return new SandboxOutputCharset(Objects.requireNonNull(fallback, "fallback"), true);
    }

    /** Whether BOM/UTF-8 auto-detection is enabled. */
    public boolean isAutoDetect() {
        return autoDetect;
    }

    /** Fixed charset when auto-detection is disabled. */
    public Optional<Charset> fixedCharset() {
        return autoDetect ? Optional.empty() : Optional.of(charset);
    }

    /** Fallback charset when auto-detection is enabled. */
    public Optional<Charset> fallbackCharset() {
        return autoDetect ? Optional.of(charset) : Optional.empty();
    }

    /** Fixed charset, or the fallback charset when auto-detection is enabled. */
    public Charset effectiveCharset() {
        return charset;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof SandboxOutputCharset)) {
            return false;
        }
        SandboxOutputCharset that = (SandboxOutputCharset) other;
        return autoDetect == that.autoDetect && charset.equals(that.charset);
    }

    @Override
    public int hashCode() {
        return Objects.hash(charset, autoDetect);
    }

    @Override
    public String toString() {
        return autoDetect
                ? "SandboxOutputCharset[autoDetect, fallback=" + charset.name() + "]"
                : "SandboxOutputCharset[fixed=" + charset.name() + "]";
    }
}
