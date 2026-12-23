package com.fulfillops.e2e;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import org.awaitility.Awaitility;

/** One packaged service in its own JVM. It can be killed and started again to simulate a crash. */
final class ServiceProcess {

    private static final Path REPOSITORY_ROOT = Path.of("").toAbsolutePath().getParent();
    private static final Path JAVA = Path.of(System.getProperty("java.home"), "bin", "java");
    private static final Duration STARTUP_TIMEOUT = Duration.ofMinutes(3);
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

    private final String name;
    private final int port;
    private final Map<String, String> environment;
    private Process process;

    ServiceProcess(String name, int port, Map<String, String> environment) {
        this.name = name;
        this.port = port;
        this.environment = environment;
    }

    ServiceProcess start() {
        Path jar = REPOSITORY_ROOT.resolve(name).resolve("target").resolve(name + ".jar");
        if (Files.notExists(jar)) {
            throw new IllegalStateException("Package the services first: " + jar + " is missing");
        }
        try {
            Path logDirectory = Files.createDirectories(Path.of("target", "service-logs"));
            ProcessBuilder builder = new ProcessBuilder(JAVA.toString(), "-Xmx192m", "-XX:+UseSerialGC",
                    "-XX:TieredStopAtLevel=1", "-jar", jar.toString());
            builder.environment().putAll(environment);
            builder.environment().put("SERVER_PORT", String.valueOf(port));
            builder.redirectErrorStream(true);
            builder.redirectOutput(ProcessBuilder.Redirect.appendTo(logDirectory.resolve(name + ".log").toFile()));
            process = builder.start();
            return this;
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    void awaitReady() {
        Awaitility.await(name + " is ready").atMost(STARTUP_TIMEOUT).pollInterval(Duration.ofMillis(300)).until(() -> {
            if (!process.isAlive()) {
                throw new IllegalStateException(name + " exited. See e2e-tests/target/service-logs/" + name + ".log");
            }
            return isReady();
        });
    }

    /** Ends the process at once, without a graceful shutdown. */
    void kill() {
        if (process != null) {
            process.destroyForcibly().onExit().join();
        }
    }

    private boolean isReady() throws InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/actuator/health/readiness"))
                .timeout(Duration.ofSeconds(3)).build();
        try {
            return HTTP.send(request, HttpResponse.BodyHandlers.discarding()).statusCode() == 200;
        } catch (IOException notListeningYet) {
            return false;
        }
    }
}
