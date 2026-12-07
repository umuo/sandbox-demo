package io.github.sandboxdemo.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.sandboxdemo.core.EnvironmentPolicy;
import io.github.sandboxdemo.core.Java8;
import io.github.sandboxdemo.core.PathPolicyValidator;
import io.github.sandboxdemo.core.ValidatedPolicy;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BuilderErgonomicsTest {

    @TempDir Path temp;

    @Test
    void policyStrictAndWorkspacePresetsAreExplicitRegardlessOfOs() {
        Path normalized = temp.toAbsolutePath().normalize();

        SandboxPolicy strict = SandboxPolicy.strict(temp).build();
        assertEquals(ReadPolicy.DECLARED_ONLY, strict.readPolicy());
        assertEquals(NetworkPolicy.DENY, strict.networkPolicy());
        assertEquals(Java8.listOf(), strict.writableRoots());
        assertEquals(Java8.listOf(normalized), strict.readableRoots());

        SandboxPolicy readOnly = SandboxPolicy.readOnlyWorkspace(temp).build();
        assertEquals(Java8.listOf(), readOnly.writableRoots());
        assertEquals(Java8.listOf(normalized), readOnly.readableRoots());

        SandboxPolicy writable = SandboxPolicy.writableWorkspace(temp).build();
        assertEquals(Java8.listOf(normalized), writable.writableRoots());

        SandboxPolicy platformDefaults = SandboxPolicy.platformDefaults(temp).build();
        assertEquals(SandboxPolicy.builder(temp).build(), platformDefaults);
    }

    @Test
    void workingDirectoryWritableToggleAndToBuilderAreOrderSafeAndIndependent() {
        Path extra = temp.resolve("generated").toAbsolutePath().normalize();
        SandboxPolicy base =
                SandboxPolicy.readOnlyWorkspace(temp)
                        .workingDirectoryWritable(true)
                        .workingDirectoryWritable(false)
                        .writableRoot(extra)
                        .maxBytesPerStream(2048)
                        .maxTotalOutputBytes(3072)
                        .minimumIsolation(SandboxIsolationLevel.OS_PROCESS)
                        .build();

        assertEquals(Java8.listOf(extra), base.writableRoots());
        assertEquals(2048, base.maxBytesPerStream());
        assertEquals(OptionalInt.of(3072), base.maxTotalOutputBytes());
        assertEquals(Optional.of(SandboxIsolationLevel.OS_PROCESS), base.minimumIsolation());

        SandboxPolicy modified =
                base.toBuilder()
                        .workingDirectoryWritable(true)
                        .unlimitedTotalOutput()
                        .noIsolationRequirement()
                        .timeout(Duration.ofSeconds(99))
                        .build();

        assertEquals(Java8.listOf(extra), base.writableRoots());
        assertEquals(OptionalInt.of(3072), base.maxTotalOutputBytes());
        assertEquals(Optional.of(SandboxIsolationLevel.OS_PROCESS), base.minimumIsolation());

        assertTrue(modified.writableRoots().contains(temp.toAbsolutePath().normalize()));
        assertTrue(modified.writableRoots().contains(extra));
        assertEquals(OptionalInt.empty(), modified.maxTotalOutputBytes());
        assertEquals(Optional.empty(), modified.minimumIsolation());
        assertEquals(Duration.ofSeconds(99), modified.timeout());
    }

    @Test
    void minimumIsolationRejectsUnknownAndReadinessExposesOptional() {
        assertThrows(
                IllegalArgumentException.class,
                () -> SandboxPolicy.builder(temp).minimumIsolation(SandboxIsolationLevel.UNKNOWN));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        SandboxRequest.builder(temp, "/bin/true")
                                .minimumIsolation(SandboxIsolationLevel.UNKNOWN));

        SandboxPolicy unrestricted = SandboxPolicy.builder(temp).noIsolationRequirement().build();
        SandboxCapabilities caps =
                new SandboxCapabilities(
                        SandboxPlatform.current(),
                        "test",
                        EnumSet.allOf(ReadPolicy.class),
                        EnumSet.allOf(NetworkPolicy.class),
                        false);
        SandboxPolicyReadiness readiness =
                new SandboxPolicyReadiness(
                        caps,
                        SandboxBackendInfo.current(SandboxPlatform.current(), "test", null),
                        unrestricted,
                        null,
                        new SandboxCleanupResult(
                                SandboxCleanupState.NOT_REQUIRED,
                                SandboxCleanupState.NOT_REQUIRED,
                                SandboxCleanupState.NOT_REQUIRED,
                                SandboxCleanupState.NOT_REQUIRED,
                                true),
                        Instant.now(),
                        Duration.ZERO);
        assertEquals(Optional.empty(), readiness.minimumIsolation());
    }

    @Test
    void requestCanBeBuiltFromReusablePolicyAndSupportsEqualsHashCode() {
        SandboxPolicy sharedPolicy =
                SandboxPolicy.strict(temp)
                        .maxBytesPerStream(4096)
                        .maxTotalOutputBytes(6144)
                        .build();
        CommandSpec command = CommandSpec.of("/bin/echo", "hello");

        SandboxRequest first =
                SandboxRequest.builder(sharedPolicy, command)
                        .environment("APP_KEY", "synthetic")
                        .standardInputUtf8("payload")
                        .outputCharset(SandboxOutputCharset.autoDetect(StandardCharsets.ISO_8859_1))
                        .build();
        SandboxRequest second =
                SandboxRequest.builder(sharedPolicy, "/bin/echo")
                        .argument("hello")
                        .environment("APP_KEY", "synthetic")
                        .standardInputUtf8("payload")
                        .outputCharset(SandboxOutputCharset.autoDetect(StandardCharsets.ISO_8859_1))
                        .build();

        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
        assertEquals(4096, first.policy().maxBytesPerStream());
        assertEquals(OptionalInt.of(6144), first.policy().maxTotalOutputBytes());
        assertNotEquals(
                first,
                SandboxRequest.builder(sharedPolicy, command)
                        .timeout(Duration.ofSeconds(12))
                        .build());
    }

    @Test
    void strictEnvironmentAndAllowEnvironmentVariableWorkTogether() throws Exception {
        Path tools = Files.createDirectory(temp.resolve("tools"));
        Path work = Files.createDirectory(temp.resolve("work"));

        SandboxRequest.Builder nonStrict = SandboxRequest.builder(work, "tool");
        assertThrows(
                IllegalStateException.class,
                () -> nonStrict.allowEnvironmentVariable("APP_MODE", "test"));

        SandboxRequest request =
                SandboxRequest.builder(work, "tool")
                        .strictEnvironment(tools)
                        .allowEnvironmentVariable("APP_MODE", "synthetic")
                        .allowPathSearch(true)
                        .build();

        assertEquals(SandboxEnvironment.defaultAllowlist(), SandboxEnvironment.defaultAllowlist());
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        SandboxRequest.builder(work, "tool")
                                .strictEnvironment(tools)
                                .allowEnvironmentVariable("LD_PRELOAD", "/tmp/bad.so"));

        ValidatedPolicy policy = PathPolicyValidator.validate(request);
        try {
            Map<String, String> env = EnvironmentPolicy.build(request, policy);
            assertEquals("synthetic", env.get("APP_MODE"));
            assertEquals(tools.toRealPath().toString(), env.get("PATH"));
        } finally {
            PathPolicyValidator.cleanup(policy);
        }
    }

    @Test
    void workspaceRequestAcceptsCommandSpec() throws Exception {
        try (SandboxWorkspace workspace = SandboxWorkspace.create(temp)) {
            SandboxRequest request =
                    workspace.request(CommandSpec.of("/bin/sh", "-c", "echo ok")).build();
            assertEquals("/bin/sh", request.command().executable());
            assertEquals(Java8.listOf("-c", "echo ok"), request.command().arguments());
            assertEquals(
                    Optional.of(workspace.temporaryParent().toAbsolutePath().normalize()),
                    request.privateTempParent());
        }
    }

    @Test
    void outputOptionsAndCharsetPreserveUnsetPolicyLimitsAndSupportAdditiveConsumers() {
        Charset gbk = Charset.forName("GBK");
        SandboxOutputCharset utf8 = SandboxOutputCharset.utf8();
        SandboxOutputCharset autoGbk = SandboxOutputCharset.autoDetect(gbk);
        assertFalse(utf8.isAutoDetect());
        assertEquals(Optional.of(StandardCharsets.UTF_8), utf8.fixedCharset());
        assertEquals(Optional.empty(), utf8.fallbackCharset());
        assertTrue(autoGbk.isAutoDetect());
        assertEquals(Optional.empty(), autoGbk.fixedCharset());
        assertEquals(Optional.of(gbk), autoGbk.fallbackCharset());

        SandboxPolicy policy =
                SandboxPolicy.builder(temp)
                        .maxBytesPerStream(8192)
                        .maxTotalOutputBytes(10000)
                        .onOutputLimit(OutputLimitAction.TERMINATE)
                        .outputCallbackMode(OutputCallbackMode.RETAINED)
                        .build();
        List<String> captured = new ArrayList<>();

        SandboxRequest request =
                SandboxRequest.builder(policy, "/bin/sh")
                        .output(
                                options ->
                                        options.stdoutCharset(autoGbk)
                                                .stderrCharset(utf8)
                                                .addStdoutTextConsumer(captured::add))
                        .build();

        assertEquals(8192, request.policy().maxBytesPerStream());
        assertEquals(OptionalInt.of(10000), request.policy().maxTotalOutputBytes());
        assertEquals(OutputLimitAction.TERMINATE, request.policy().onOutputLimit());
        assertEquals(OutputCallbackMode.RETAINED, request.policy().outputCallbackMode());
        assertEquals(autoGbk, request.stdoutOutputCharset());
        assertEquals(utf8, request.stderrOutputCharset());
        assertNotNull(request.stdoutTextConsumer());

        request.stdoutTextConsumer().accept("line");
        assertEquals(Java8.listOf("line"), captured);
    }

    @Test
    void smartListenerAndNullCheckBehaviorsAvoidUnusedCallbacks() {
        List<String> byteEvents = new ArrayList<>();
        SandboxRequest byteOnly =
                SandboxRequest.builder(temp, "/bin/sh")
                        .addOutputListener(
                                SandboxOutputListener.of(
                                        bytes -> byteEvents.add("out:" + bytes.length), null))
                        .build();
        assertNotNull(byteOnly.stdoutConsumer());
        assertNull(byteOnly.stderrConsumer());
        assertNull(byteOnly.stdoutTextConsumer());
        assertNull(byteOnly.stderrTextConsumer());

        List<String> textEvents = new ArrayList<>();
        SandboxRequest textOnly =
                SandboxRequest.builder(temp, "/bin/sh")
                        .addOutputListener(SandboxOutputListener.ofText(textEvents::add, null))
                        .build();
        assertNull(textOnly.stdoutConsumer());
        assertNull(textOnly.stderrConsumer());
        assertNotNull(textOnly.stdoutTextConsumer());
        assertNull(textOnly.stderrTextConsumer());

        assertThrows(
                NullPointerException.class,
                () -> SandboxRequest.builder(temp, "/bin/sh").stdoutConsumer(null));
        assertThrows(
                NullPointerException.class,
                () -> SandboxRequest.builder(temp, "/bin/sh").stderrConsumer(null));
        assertThrows(
                NullPointerException.class,
                () -> SandboxRequest.builder(temp, "/bin/sh").addOutputListener(null));
    }

    @Test
    void resourceLimitsProvideOptionalAccessorsAndMebibyteHelpers() {
        SandboxResourceLimits empty = SandboxResourceLimits.none();
        assertFalse(empty.memoryLimitBytes().isPresent());
        assertFalse(empty.maxProcesses().isPresent());
        assertFalse(empty.cpuTimeLimit().isPresent());
        assertFalse(empty.diskLimitBytes().isPresent());

        SandboxResourceLimits limits =
                SandboxResourceLimits.builder()
                        .memoryMiB(512)
                        .diskMiB(64)
                        .processes(16)
                        .cpuTime(Duration.ofSeconds(15))
                        .build();
        assertEquals(512L * 1024 * 1024, limits.memoryLimitBytes().getAsLong());
        assertEquals(64L * 1024 * 1024, limits.diskLimitBytes().getAsLong());
        assertEquals(16, limits.maxProcesses().getAsInt());
        assertEquals(Duration.ofSeconds(15), limits.cpuTimeLimit().get());

        assertThrows(
                IllegalArgumentException.class,
                () -> SandboxResourceLimits.builder().memoryMiB(Long.MAX_VALUE));
        assertThrows(
                IllegalArgumentException.class, () -> SandboxResourceLimits.builder().diskMiB(0));
    }
}
