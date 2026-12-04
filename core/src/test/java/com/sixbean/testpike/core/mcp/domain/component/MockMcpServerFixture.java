package com.sixbean.testpike.core.mcp.domain.component;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;


public final class MockMcpServerFixture implements AutoCloseable {

    /**
     * Ports already handed out in this JVM. A port freed by an earlier fixture
     * can be re-picked by the kernel for a later one; the shared HTTP client
     * still holds an idle pooled connection to that host:port, so the first
     * request of the new test reaches a connection the fresh server never
     * opened and the kernel answers with RST ("Connection reset"). Claiming
     * each port for the whole run removes that reuse window without retrying
     * or relaxing the assertions.
     */
    private static final Set<Integer> CLAIMED_PORTS = ConcurrentHashMap.newKeySet();

    
    private static final Path REPO_ROOT = Path.of("..").toAbsolutePath().normalize();
    private static final Path SCRIPT = REPO_ROOT.resolve("scripts/mock-mcp-server.py");
    /**
     * Stub output used to be discarded, which made an intermittent
     * "Connection reset" impossible to attribute: a handler thread that dies
     * mid-response closes the socket and the client only sees the reset. Each
     * fixture now keeps its stub stdout/stderr under the build directory so a
     * failed run can be read back from the server side.
     */
    private static final Path LOG_DIR = REPO_ROOT.resolve("core/target/mock-mcp-logs");

    private final Process process;
    private final int port;
    private final Path authLog;
    private final Path stubLog;

    private MockMcpServerFixture(Process process, int port, Path authLog, Path stubLog) {
        this.process = process;
        this.port = port;
        this.authLog = authLog;
        this.stubLog = stubLog;
    }

    public Path stubLog() {
        return stubLog;
    }
    

    
    public static MockMcpServerFixture start(String mode) throws IOException, InterruptedException {
        return start(mode, "unnamed");
    }

    /**
     * Same as {@link #start(String)}, but stamps the caller's capability label
     * into the stub log as a {@code TEST} line. A round can start several stubs
     * and the stub log used to carry only the port, so a failing case could not
     * be mapped to the server it dialed and request counts had to be guessed.
     */
    public static MockMcpServerFixture start(String mode, String testName)
            throws IOException, InterruptedException {
        int port = freePort();
        Path authLog = Files.createTempFile("mockmcp-auth-" + mode + "-", ".txt");
        Files.createDirectories(LOG_DIR);
        Path stubLog = LOG_DIR.resolve("stub-" + port + "-" + mode + ".log");
        ProcessBuilder pb = new ProcessBuilder("python3", SCRIPT.toString(),
                "--port", String.valueOf(port), "--mode", mode,
                "--test-name", testName,
                "--auth-log", authLog.toString());
        pb.redirectErrorStream(true);
        pb.redirectOutput(stubLog.toFile());
        Process p = pb.start();
        try {
            waitReady(port, p);
        } catch (IOException e) {
            throw new IOException(e.getMessage() + "(stub log: " + stubLog + ")", e);
        }
        return new MockMcpServerFixture(p, port, authLog, stubLog);
    }

    public String endpoint() {
        return "http://127.0.0.1:" + port + "/mcp";
    }

    
    public String authLogContent() throws IOException {
        return Files.readString(authLog);
    }

    @Override
    public void close() {
        process.destroy();
        try {
            if (!process.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) {
                process.destroyForcibly();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
        }
        try {
            Files.deleteIfExists(authLog);
        } catch (IOException ignored) {
        }
    }

    private static int freePort() throws IOException {
        for (int attempt = 0; attempt < 64; attempt++) {
            try (ServerSocket s = new ServerSocket(0)) {
                int port = s.getLocalPort();
                if (CLAIMED_PORTS.add(port)) {
                    return port;
                }
            }
        }
        throw new IOException("no unclaimed ephemeral port available for the mock MCP server");
    }

    private static void waitReady(int port, Process p) throws InterruptedException, IOException {
        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline) {
            if (!p.isAlive()) {
                throw new IOException("mock-mcp-server exited early (check the mode argument and the python3 environment)");
            }
            try (java.net.Socket s = new java.net.Socket()) {
                s.connect(new InetSocketAddress("127.0.0.1", port), 200);
                return;
            } catch (IOException e) {
                Thread.sleep(150);
            }
        }
        throw new IOException("mock-mcp-server port " + port + " was not ready within 10s");
    }
}
