package com.mcmaps;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.GZIPOutputStream;

/**
 * Non-blocking HTTP client that gzip-compresses JSON payloads and streams them
 * to the decoupled MC Maps Blazor backend off the main Minecraft server thread.
 */
public final class McMapsHttpClient {
    private static final Gson GSON = new GsonBuilder().create();

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "MCMaps-Streamer");
        t.setDaemon(true);
        return t;
    });

    private final AtomicLong totalChunksPushed = new AtomicLong();
    private final AtomicLong failedRequests = new AtomicLong();

    public void postAsync(String path, Object payload, int chunkCountForStats) {
        String baseUrl = McMapsConfig.ENDPOINT_URL.get();
        String apiKey = McMapsConfig.API_KEY.get();
        if (baseUrl == null || baseUrl.isBlank()) return;

        String url = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) + path : baseUrl + path;

        executor.submit(() -> {
            try {
                byte[] jsonBytes = GSON.toJson(payload).getBytes(StandardCharsets.UTF_8);
                byte[] gzBytes = gzip(jsonBytes);

                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create(url))
                        .timeout(Duration.ofSeconds(10))
                        .header("Content-Type", "application/json")
                        .header("Content-Encoding", "gzip")
                        .header("X-MCMaps-Key", apiKey)
                        .POST(HttpRequest.BodyPublishers.ofByteArray(gzBytes))
                        .build();

                HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
                if (resp.statusCode() >= 200 && resp.statusCode() < 300) {
                    if (chunkCountForStats > 0) {
                        totalChunksPushed.addAndGet(chunkCountForStats);
                    }
                } else {
                    failedRequests.incrementAndGet();
                    McMapsMod.LOGGER.warn("MC Maps backend returned {} for {}: {}", resp.statusCode(), path, resp.body());
                }
            } catch (Exception ex) {
                failedRequests.incrementAndGet();
                McMapsMod.LOGGER.debug("MC Maps push to {} failed: {}", path, ex.getMessage());
            }
        });
    }

    public long getTotalChunksPushed() {
        return totalChunksPushed.get();
    }

    public long getFailedRequests() {
        return failedRequests.get();
    }

    private static byte[] gzip(byte[] raw) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(raw.length / 2);
        try (GZIPOutputStream gz = new GZIPOutputStream(baos)) {
            gz.write(raw);
        }
        return baos.toByteArray();
    }
}
