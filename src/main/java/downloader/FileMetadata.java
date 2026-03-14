package downloader;

// Metadata from a HEAD request: content length and whether the server supports byte ranges.
public record FileMetadata(long contentLength, boolean acceptRanges) {}
