import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import downloader.FileDownloader;
import downloader.FileMetadata;
import downloader.HttpUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Execution(ExecutionMode.SAME_THREAD)
class FileDownloaderTest {

    private HttpServer server;
    private int port;
    private byte[] serverContent;
    private boolean sendAcceptRanges = true;
    private String lastRangeHeader;

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() throws IOException {
        sendAcceptRanges = true; 
        server = HttpServer.create(new InetSocketAddress(0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        port = server.getAddress().getPort();
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    private void startServerWithContent(byte[] content) {
        serverContent = content;
        lastRangeHeader = null;
        server.createContext("/file", this::handle);
        server.start();
    }

    private void handle(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod();
        try {
            if ("HEAD".equalsIgnoreCase(method)) {
                exchange.getResponseHeaders().set("Content-Length", String.valueOf(serverContent.length));
                if (sendAcceptRanges) {
                    exchange.getResponseHeaders().set("Accept-Ranges", "bytes");
                }
                exchange.sendResponseHeaders(200, -1);
                exchange.close();
                return;
            }

            if ("GET".equalsIgnoreCase(method)) {
                String rangeHeader = exchange.getRequestHeaders().getFirst("Range");
                lastRangeHeader = rangeHeader;  // for test5 only; parsing uses rangeHeader to avoid races

                if (rangeHeader == null || rangeHeader.isEmpty()) {
                    exchange.getResponseHeaders().set("Content-Length", String.valueOf(serverContent.length));
                    exchange.sendResponseHeaders(200, serverContent.length);
                    try (OutputStream out = exchange.getResponseBody()) {
                        out.write(serverContent);
                    }
                    return;
                }

                if (!rangeHeader.startsWith("bytes=")) {
                    exchange.sendResponseHeaders(400, -1);
                    exchange.close();
                    return;
                }
                String range = rangeHeader.substring(6).trim();
                String[] parts = range.split("-");
                long start = Long.parseLong(parts[0].trim());
                long end = parts.length > 1 && !parts[1].isEmpty()
                        ? Long.parseLong(parts[1].trim())
                        : serverContent.length - 1;
                end = Math.min(end, serverContent.length - 1);

                int len = (int) (end - start + 1);
                byte[] chunk = new byte[len];
                System.arraycopy(serverContent, (int) start, chunk, 0, len);

                exchange.getResponseHeaders().set("Content-Length", String.valueOf(len));
                exchange.getResponseHeaders().set("Content-Range", "bytes " + start + "-" + end + "/" + serverContent.length);
                exchange.sendResponseHeaders(206, len);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(chunk);
                }
                return;
            }

            exchange.sendResponseHeaders(405, -1);
        } finally {
            exchange.close();
        }
    }

    private String baseUrl() {
        return "http://localhost:" + port + "/file";
    }

    // HEAD request returns correct Content-Length and Accept-Ranges: bytes.
    @Test
    void test1() throws Exception {
        System.out.println("Test 1 start...");
        byte[] content = new byte[1000];
        for (int i = 0; i < content.length; i++) {
            content[i] = (byte) (i % 256);
        }
        startServerWithContent(content);

        FileMetadata meta = HttpUtils.head(URI.create(baseUrl()));

        assertEquals(1000, meta.contentLength());
        assertTrue(meta.acceptRanges());
        System.out.println("Test 1 end...");
    }

    // Single-chunk download produces the same bytes as server content.
    @Test
    void test2() throws Exception {
        System.out.println("Test 2 start...");
        byte[] content = new byte[100];
        for (int i = 0; i < content.length; i++) {
            content[i] = (byte) ('A' + (i % 26));
        }
        startServerWithContent(content);

        Path out = tempDir.resolve("single.bin");
        FileDownloader.download(baseUrl(), out, 1);

        assertArrayEquals(content, Files.readAllBytes(out));
        System.out.println("Test 2 end...");
    }

    // Four chunks are downloaded and concatenated in the right order.
    @Test
    void test3() throws Exception {
        System.out.println("Test 3 start...");
        int total = 1000;
        byte[] content = new byte[total];
        int chunkSize = 250;
        for (int c = 0; c < 4; c++) {
            byte fill = (byte) ('a' + c);
            for (int i = 0; i < chunkSize; i++) {
                content[c * chunkSize + i] = fill;
            }
        }
        startServerWithContent(content);

        Path out = tempDir.resolve("multi.bin");
        FileDownloader.download(baseUrl(), out, 4);

        assertArrayEquals(content, Files.readAllBytes(out));
        System.out.println("Test 3 end...");
    }

    // Output order is correct even when chunks complete in random order.
    @Test
    void test4() throws Exception {
        System.out.println("Test 4 start...");
        byte[] content = new byte[400];
        for (int i = 0; i < content.length; i++) {
            content[i] = (byte) (i % 256);
        }
        startServerWithContent(content);

        Path out = tempDir.resolve("order.bin");
        FileDownloader.download(baseUrl(), out, 4);

        assertArrayEquals(content, Files.readAllBytes(out));
        System.out.println("Test 4 end...");
    }

    // GET requests for chunks send the Range header (bytes=start-end).
    @Test
    void test5() throws Exception {
        System.out.println("Test 5 start...");
        byte[] content = new byte[1000];
        for (int i = 0; i < content.length; i++) {
            content[i] = (byte) i;
        }
        startServerWithContent(content);

        Path out = tempDir.resolve("range.bin");
        FileDownloader.download(baseUrl(), out, 4);

        assertArrayEquals(content, Files.readAllBytes(out));
        assertTrue(lastRangeHeader != null && lastRangeHeader.startsWith("bytes="));
        System.out.println("Test 5 end...");
    }

    // When server has no Accept-Ranges, downloader falls back to one full GET.
    @Test
    void test6() throws Exception {
        System.out.println("Test 6 start...");
        sendAcceptRanges = false;
        byte[] content = new byte[200];
        for (int i = 0; i < content.length; i++) {
            content[i] = (byte) (i * 3);
        }
        startServerWithContent(content);

        Path out = tempDir.resolve("fallback.bin");
        FileDownloader.download(baseUrl(), out, 8);

        assertArrayEquals(content, Files.readAllBytes(out));
        System.out.println("Test 6 end...");
    }

    // Empty file (Content-Length 0) results in an empty output file.
    @Test
    void test7() throws Exception {
        System.out.println("Test 7 start...");
        byte[] content = new byte[0];
        startServerWithContent(content);

        Path out = tempDir.resolve("empty.bin");
        FileDownloader.download(baseUrl(), out, 4);

        assertArrayEquals(content, Files.readAllBytes(out));
        assertEquals(0, Files.size(out));
        System.out.println("Test 7 end...");
    }

    // One-byte file downloads correctly.
    @Test
    void test8() throws Exception {
        System.out.println("Test 8 start...");
        byte[] content = new byte[] { 0x42 };
        startServerWithContent(content);

        Path out = tempDir.resolve("onebyte.bin");
        FileDownloader.download(baseUrl(), out, 4);

        assertArrayEquals(content, Files.readAllBytes(out));
        System.out.println("Test 8 end...");
    }

    // Two-arg download(url, path) uses default chunk count and succeeds.
    @Test
    void test9() throws Exception {
        System.out.println("Test 9 start...");
        byte[] content = new byte[800];
        for (int i = 0; i < content.length; i++) {
            content[i] = (byte) (i & 0xFF);
        }
        startServerWithContent(content);

        Path out = tempDir.resolve("default.bin");
        FileDownloader.download(baseUrl(), out);

        assertArrayEquals(content, Files.readAllBytes(out));
        System.out.println("Test 9 end...");
    }

    // Many chunks (16) still produce the correct combined file.
    @Test
    void test10() throws Exception {
        System.out.println("Test 10 start...");
        byte[] content = new byte[512];
        for (int i = 0; i < content.length; i++) {
            content[i] = (byte) (i % 37);
        }
        startServerWithContent(content);

        Path out = tempDir.resolve("many.bin");
        FileDownloader.download(baseUrl(), out, 16);

        assertArrayEquals(content, Files.readAllBytes(out));
        System.out.println("Test 10 end...");
    }

    // File smaller than requested chunk count (20 bytes, 8 chunks) downloads correctly.
    @Test
    void test11() throws Exception {
        System.out.println("Test 11 start...");
        byte[] content = new byte[20];
        for (int i = 0; i < content.length; i++) {
            content[i] = (byte) ('0' + (i % 10));
        }
        startServerWithContent(content);

        Path out = tempDir.resolve("small.bin");
        FileDownloader.download(baseUrl(), out, 8);

        assertArrayEquals(content, Files.readAllBytes(out));
        System.out.println("Test 11 end...");
    }

    // File size exactly divisible by chunk count (5 x 100 bytes) produces correct output.
    @Test
    void test12() throws Exception {
        System.out.println("Test 12 start...");
        int chunkSize = 100;
        int chunks = 5;
        byte[] content = new byte[chunkSize * chunks];
        for (int i = 0; i < content.length; i++) {
            content[i] = (byte) (i / chunkSize);
        }
        startServerWithContent(content);

        Path out = tempDir.resolve("exact.bin");
        FileDownloader.download(baseUrl(), out, chunks);

        assertArrayEquals(content, Files.readAllBytes(out));
        System.out.println("Test 12 end...");
    }
}
