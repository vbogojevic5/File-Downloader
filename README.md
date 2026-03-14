# Parallel File Downloader

A Java application that downloads files from a web server by fetching byte ranges in parallel and combining them into a single file.

## What it does

- Sends a **HEAD** request to the URL to get `Accept-Ranges` and `Content-Length`.
- If the server supports range requests (`Accept-Ranges: bytes`), splits the file into chunks and downloads them **in parallel** using **GET** with a `Range` header (e.g. `Range: bytes=0-1023`).
- Combines the chunks in order and writes the result to a file.
- If the server does not support ranges, falls back to a single full GET.

## Project structure

```
src/main/java/downloader/
    FileMetadata.java   – value type for content length and accept-ranges
    HttpUtils.java      – HEAD request and GET with Range
    ChunkDownloader.java – downloads one byte range
    FileDownloader.java  – orchestrates parallel download and writes file

src/test/java/
    FileDownloaderTest.java – unit tests using an in-process HTTP server
```

## Requirements

- **Java 23** (or adjust `pom.xml` for 17+)
- **Maven** (or use the Maven support in your IDE)

## Running the tests

**From the command line:**

```bash
mvn test
```

**From IntelliJ IDEA:**

- Open **FileDownloaderTest.java**, then click the green run icon next to the class name (to run all tests) or next to a single test method.
- Or use **Run → Run 'FileDownloaderTest'** after selecting the test class.

Tests use a local in-process HTTP server that simulates range requests; no Docker or external server is required.

## Trying it with a real server

You can serve files locally with Apache via Docker and then download them:

```bash
docker run --rm -p 8080:80 -v /path/to/your/local/directory:/usr/local/apache2/htdocs/ httpd:latest
```

Example URL: `http://localhost:8080/my-file.txt`

The project does not include a `main()` entry point. To run the downloader from the command line, add a small class that calls `FileDownloader.download(url, outputPath)` with your URL and output path, or call it from your own code.
