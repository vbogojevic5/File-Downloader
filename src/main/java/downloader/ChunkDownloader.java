package downloader;

import java.io.IOException;
import java.net.URI;

public final class ChunkDownloader {

    private ChunkDownloader() {}

    // Downloads the byte range [start, end] (inclusive) from the given URL.
    public static byte[] downloadChunk(URI url, long start, long end) throws IOException, InterruptedException {
        return HttpUtils.fetchRange(url, start, end);
    }
}
