package com.example.rawclient;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * A plain-Java MCP client with no Spring and no MCP SDK. It speaks both transports directly over
 * java.net.http.HttpClient, so each HTTP call is visible in the code.
 *
 * Both clients run the same MCP conversation:
 *   initialize -> notifications/initialized -> tools/list -> tools/call(add) -> tools/call(serverTime)
 * Only the transport (how the JSON-RPC messages travel over HTTP) is different.
 *
 * Usage: java -jar mcp-raw-client.jar [sseBaseUrl] [streamableBaseUrl]
 */
public class RawMcpClient {

    static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    static final Pattern ID = Pattern.compile("\"id\"\\s*:\\s*(\\d+)");

    public static void main(String[] args) throws Exception {
        String sseBase = args.length > 0 ? args[0] : "http://localhost:8081";
        String streamableBase = args.length > 1 ? args[1] : "http://localhost:8082";

        banner("1) Legacy HTTP+SSE client -> " + sseBase);
        try (SseTransport sse = new SseTransport(sseBase)) {
            runConversation(sse, "2024-11-05");
        }

        banner("2) Streamable HTTP client -> " + streamableBase);
        try (StreamableHttpTransport streamable = new StreamableHttpTransport(streamableBase)) {
            runConversation(streamable, "2025-06-18");
        }
    }

    /** The MCP conversation is the same for both transports. */
    static void runConversation(McpTransport t, String protocolVersion) throws Exception {
        t.request(1, "initialize", """
                {"protocolVersion":"%s","capabilities":{},"clientInfo":{"name":"raw-java-client","version":"1.0"}}"""
                .formatted(protocolVersion));
        t.notify("notifications/initialized");
        t.request(2, "tools/list", "{}");
        t.request(3, "tools/call", """
                {"name":"add","arguments":{"a":2,"b":3}}""");
        t.request(4, "tools/call", """
                {"name":"serverTime","arguments":{}}""");
    }

    // ------------------------------------------------------------------------------------------

    interface McpTransport extends AutoCloseable {
        /** Send a JSON-RPC request and block until its response arrives. */
        String request(int id, String method, String paramsJson) throws Exception;

        /** Send a JSON-RPC notification (no id, no response expected). */
        void notify(String method) throws Exception;
    }

    // ==========================================================================================
    //  Legacy HTTP+SSE  (MCP spec 2024-11-05)
    //  - GET /sse opens a long-lived stream. The first event ("endpoint") says where to POST.
    //  - Every POST returns an empty body. ALL responses arrive later on the GET stream, so the
    //    client has to match each response to its request by JSON-RPC id.
    // ==========================================================================================
    static class SseTransport implements McpTransport {
        private final String baseUrl;
        private final CompletableFuture<String> endpoint = new CompletableFuture<>();
        private final Map<Integer, CompletableFuture<String>> pending = new ConcurrentHashMap<>();
        private final CompletableFuture<HttpResponse<Stream<String>>> stream;
        private String postUrl;

        SseTransport(String baseUrl) throws Exception {
            this.baseUrl = baseUrl;
            HttpRequest get = HttpRequest.newBuilder(URI.create(baseUrl + "/sse"))
                    .header("Accept", "text/event-stream").GET().build();
            log("--> GET  /sse   (opening the long-lived stream that carries every response)");

            // Read the stream asynchronously, one line at a time, for the whole session.
            stream = HTTP.sendAsync(get, HttpResponse.BodyHandlers.ofLines());
            stream.thenAccept(resp -> readEvents(resp.body()));

            postUrl = baseUrl + endpoint.get(10, TimeUnit.SECONDS);
            log("<-- SSE event 'endpoint': POST messages to " + postUrl);
        }

        private void readEvents(Stream<String> lines) {
            String[] event = {"message"};
            lines.forEach(line -> {
                if (line.startsWith("event:")) {
                    event[0] = line.substring(6).trim();
                } else if (line.startsWith("data:")) {
                    String data = line.substring(5).trim();
                    if (event[0].equals("endpoint")) {
                        endpoint.complete(data);
                    } else {
                        log("<-- SSE event 'message' on the GET stream: " + data);
                        Matcher m = ID.matcher(data);
                        if (m.find()) {
                            CompletableFuture<String> f = pending.remove(Integer.parseInt(m.group(1)));
                            if (f != null) f.complete(data);
                        }
                    }
                } else if (line.isEmpty()) {
                    event[0] = "message";
                }
            });
        }

        @Override
        public String request(int id, String method, String params) throws Exception {
            CompletableFuture<String> reply = new CompletableFuture<>();
            pending.put(id, reply);                       // register BEFORE posting: the reply may beat the POST
            post(jsonRpc(id, method, params));
            return reply.get(10, TimeUnit.SECONDS);       // wait for it to show up on the SSE stream
        }

        @Override
        public void notify(String method) throws Exception {
            post("{\"jsonrpc\":\"2.0\",\"method\":\"" + method + "\"}");
        }

        private void post(String body) throws Exception {
            log("--> POST " + postUrl.replace(baseUrl, "") + "  " + body);
            HttpResponse<String> resp = HTTP.send(
                    HttpRequest.newBuilder(URI.create(postUrl))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                    HttpResponse.BodyHandlers.ofString());
            log("<-- HTTP " + resp.statusCode() + " body=" + (resp.body().isEmpty() ? "(empty)" : resp.body()));
        }

        @Override
        public void close() {
            // The only way to end an HTTP+SSE session: drop the stream.
            stream.thenAccept(r -> r.body().close());
            stream.cancel(true);
            log("--- closed the SSE stream (session ends with the connection)");
        }
    }

    // ==========================================================================================
    //  Streamable HTTP  (MCP spec 2025-03-26 and later)
    //  - A single endpoint (/mcp). Every message is a POST.
    //  - The response comes back on the SAME HTTP exchange: either plain JSON or a short SSE
    //    stream (Content-Type: text/event-stream) that ends with the result.
    //  - The session id comes from the Mcp-Session-Id response header. Close it with DELETE.
    // ==========================================================================================
    static class StreamableHttpTransport implements McpTransport {
        private final String url;
        private String sessionId;

        StreamableHttpTransport(String baseUrl) {
            this.url = baseUrl + "/mcp";
        }

        @Override
        public String request(int id, String method, String params) throws Exception {
            HttpResponse<String> resp = post(jsonRpc(id, method, params));
            String contentType = resp.headers().firstValue("Content-Type").orElse("");
            String result = contentType.startsWith("text/event-stream")
                    ? lastSseData(resp.body())            // server chose to stream the reply
                    : resp.body();                        // server replied with plain JSON
            log("<-- HTTP " + resp.statusCode() + " [" + contentType + "] " + result);
            return result;
        }

        @Override
        public void notify(String method) throws Exception {
            HttpResponse<String> resp = post("{\"jsonrpc\":\"2.0\",\"method\":\"" + method + "\"}");
            log("<-- HTTP " + resp.statusCode() + " (notification accepted, no body)");
        }

        private HttpResponse<String> post(String body) throws Exception {
            log("--> POST /mcp" + (sessionId != null ? " [Mcp-Session-Id]" : "") + "  " + body);
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url))
                    .header("Content-Type", "application/json")
                    // The client must accept both forms of reply:
                    .header("Accept", "application/json, text/event-stream")
                    .POST(HttpRequest.BodyPublishers.ofString(body));
            if (sessionId != null) b.header("Mcp-Session-Id", sessionId);

            HttpResponse<String> resp = HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString());
            if (sessionId == null) {
                resp.headers().firstValue("Mcp-Session-Id").ifPresent(s -> {
                    sessionId = s;
                    log("    (server assigned Mcp-Session-Id: " + s + ")");
                });
            }
            return resp;
        }

        private static String lastSseData(String body) {
            String data = "";
            for (String line : body.split("\n")) {
                if (line.startsWith("data:")) data = line.substring(5).trim();
            }
            return data;
        }

        @Override
        public void close() throws Exception {
            if (sessionId == null) return;
            HttpResponse<Void> resp = HTTP.send(
                    HttpRequest.newBuilder(URI.create(url)).header("Mcp-Session-Id", sessionId).DELETE().build(),
                    HttpResponse.BodyHandlers.discarding());
            log("--> DELETE /mcp  <-- HTTP " + resp.statusCode() + " (session explicitly terminated)");
        }
    }

    // ------------------------------------------------------------------------------------------

    static String jsonRpc(int id, String method, String paramsJson) {
        return "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"" + method + "\",\"params\":" + paramsJson.strip() + "}";
    }

    static void log(String s) {
        System.out.println(s);
    }

    static void banner(String s) {
        System.out.println("\n==================== " + s + " ====================");
    }
}
