package com.krikbuzz.ai;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.function.Function;

/**
 * Stands in for the Gemini REST API in tests. Replies are scripted (queue first, then a default handler).
 * The response shapes mirror Google's published GenerateContentResponse schema; no real API output is copied.
 */
final class GeminiStub implements AutoCloseable {

    record Request(String method, String path, String query, String apiKeyHeader, String body) {
    }

    record Reply(int status, String body) {
    }

    private final HttpServer server;
    private final ConcurrentLinkedQueue<Reply> script = new ConcurrentLinkedQueue<>();
    final List<Request> requests = new CopyOnWriteArrayList<>();
    /** When > 0, the stub sends headers and part of the body, then stalls this long (a slow upstream). */
    volatile long stallBodyMs = 0;
    volatile Function<Request, Reply> fallback = r -> new Reply(200, text("Stub commentary.", "STOP"));

    GeminiStub() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            Request req = new Request(ex.getRequestMethod(), ex.getRequestURI().getPath(), ex.getRequestURI().getQuery(),
                    ex.getRequestHeaders().getFirst("x-goog-api-key"), body);
            requests.add(req);
            Reply r = script.poll();
            if (r == null) r = fallback.apply(req);
            byte[] bytes = r.body().getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(r.status(), bytes.length);
            try (OutputStream os = ex.getResponseBody()) {
                if (stallBodyMs > 0) {
                    os.write(bytes, 0, Math.min(10, bytes.length));
                    os.flush();
                    try {
                        Thread.sleep(stallBodyMs);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    os.write(bytes, Math.min(10, bytes.length), bytes.length - Math.min(10, bytes.length));
                } else {
                    os.write(bytes);
                }
            } catch (IOException ignored) {
                // client gave up (read timeout); nothing to do
            }
        });
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
    }

    String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/v1beta";
    }

    void enqueue(int status, String body) {
        script.add(new Reply(status, body));
    }

    void reset() {
        stallBodyMs = 0;
        script.clear();
        requests.clear();
    }

    static String text(String text, String finish) {
        return """
                {"candidates":[{"content":{"role":"model","parts":[{"text":%s}]},"finishReason":"%s"}],
                 "usageMetadata":{"promptTokenCount":120,"candidatesTokenCount":12},"modelVersion":"stub-model"}"""
                .formatted(com.fasterxml.jackson.databind.node.TextNode.valueOf(text).toString(), finish);
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
