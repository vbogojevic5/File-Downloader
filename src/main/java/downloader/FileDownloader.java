package downloader;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

// Downloads a file from a URL in parallel chunks and writes the combined result to a file.
public final class FileDownloader {

    private static final int DEFAULT_CHUNK_COUNT = 8;
    private static final int MAX_CHUNKS = 32;

    private FileDownloader() {}

    /**
     * Downloads the resource at the given URL to the output path using parallel chunk downloads.
     *
     * @param url        the URL of the file (e.g. http://localhost:8080/my-file.txt)
     * @param outputPath where to write the downloaded file
     * @param numChunks  number of chunks to download in parallel (ignored if server does not support ranges)
     */
    public static void download(String url, Path outputPath, int numChunks) throws IOException, InterruptedException {
        URI uri = URI.create(url);
        FileMetadata meta = HttpUtils.head(uri);

        if (meta.contentLength() < 0) {
            // Unknown length: fall back to full GET
            byte[] full = HttpUtils.fetchFull(uri);
            Files.write(outputPath, full);
            return;
        }

        if (!meta.acceptRanges() || numChunks <= 1 || meta.contentLength() == 0) {
            byte[] full = HttpUtils.fetchFull(uri);
            Files.write(outputPath, full);
            return;
        }

        int chunks = Math.min(numChunks, MAX_CHUNKS);
        long total = meta.contentLength();
        long chunkSize = (total + chunks - 1) / chunks;

        List<long[]> ranges = new ArrayList<>();
        long pos = 0;
        while (pos < total) {
            long end = Math.min(pos + chunkSize - 1, total - 1);
            ranges.add(new long[]{pos, end});
            pos = end + 1;
        }

        ExecutorService executor = Executors.newFixedThreadPool(ranges.size());
        try {
            List<CompletableFuture<byte[]>> futures = new ArrayList<>();
            for (int i = 0; i < ranges.size(); i++) {
                final int index = i;
                CompletableFuture<byte[]> future = CompletableFuture.supplyAsync(() -> {
                    long[] r = ranges.get(index);
                    try {
                        return ChunkDownloader.downloadChunk(uri, r[0], r[1]);
                    } catch (IOException | InterruptedException e) {
                        throw new RuntimeException(e);
                    }
                }, executor);
                futures.add(future);
            }

            List<byte[]> parts = new ArrayList<>();
            for (CompletableFuture<byte[]> f : futures) {
                parts.add(f.join());
            }

            byte[] combined = combine(parts);
            Files.write(outputPath, combined);
        } finally {
            executor.shutdown();
        }
    }

    // Downloads using a default number of chunks (8).
    public static void download(String url, Path outputPath) throws IOException, InterruptedException {
        download(url, outputPath, DEFAULT_CHUNK_COUNT);
    }

    private static byte[] combine(List<byte[]> parts) {
        int total = 0;
        for (byte[] part : parts) {
            total += part.length;
        }
        byte[] result = new byte[total];
        int offset = 0;
        for (byte[] part : parts) {
            System.arraycopy(part, 0, result, offset, part.length);
            offset += part.length;
        }
        return result;
    }
}
