package downloader;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

// HTTP utilities: HEAD for metadata and GET with Range for partial content.
public final class HttpUtils {

    private static final HttpClient SHARED_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private HttpUtils() {}

    // Sends a HEAD request and returns Accept-Ranges and Content-Length.
    public static FileMetadata head(URI url) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(url)
                .method("HEAD", HttpRequest.BodyPublishers.noBody())
                .timeout(Duration.ofSeconds(10))
                .build();

        HttpResponse<Void> response = SHARED_CLIENT.send(request, HttpResponse.BodyHandlers.discarding());

        if (response.statusCode() != 200 && response.statusCode() != 206) {
            throw new IOException("HEAD failed: " + response.statusCode());
        }

        long contentLength = -1;
        String contentLengthHeader = response.headers().firstValue("Content-Length").orElse(null);
        if (contentLengthHeader != null) {
            contentLength = Long.parseLong(contentLengthHeader.trim());
        }

        String acceptRanges = response.headers().firstValue("Accept-Ranges").orElse("").trim();
        boolean supportsRanges = "bytes".equalsIgnoreCase(acceptRanges);

        return new FileMetadata(contentLength, supportsRanges);
    }

    // Fetches the byte range [start, end] (inclusive). Uses Range: bytes=start-end.
    // Uses a new client per call so parallel range requests do not share connections or buffers.
    public static byte[] fetchRange(URI url, long start, long end) throws IOException, InterruptedException {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
        HttpRequest request = HttpRequest.newBuilder()
                .uri(url)
                .header("Range", "bytes=" + start + "-" + end)
                .timeout(Duration.ofSeconds(30))
                .GET()
                .build();

        HttpResponse<byte[]> response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());

        int code = response.statusCode();
        if (code == 200) {
            return response.body().clone();
        }
        if (code != 206) {
            throw new IOException("GET Range failed: " + code);
        }

        return response.body().clone();
    }

    // Full GET without Range (for fallback when server does not support ranges).
    public static byte[] fetchFull(URI url) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(url)
                .timeout(Duration.ofSeconds(60))
                .GET()
                .build();

        HttpResponse<byte[]> response = SHARED_CLIENT.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200) {
            throw new IOException("GET failed: " + response.statusCode());
        }
        return response.body();
    }
}
