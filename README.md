# MCP Transport POC — HTTP+SSE vs Streamable HTTP (Spring AI 1.1.5)

One Spring AI MCP server, run twice with different transports, plus one Spring AI MCP client
that talks to both. The tools and the client code are the same in both cases, so the **only** difference is the transport.

## Plan

| Step | What | Where |
|------|------|-------|
| 1 | Build a single MCP server exposing two tools (`serverTime`, `add`) | `mcp-server/` |
| 2 | Run it with profile `sse` (port 8081) → legacy **HTTP+SSE** transport | `application-sse.properties` |
| 3 | Run it with profile `streamable` (port 8082) → **Streamable HTTP** transport | `application-streamable.properties` |
| 4 | Spring AI client connects to both and calls the same tools | `mcp-client/` |
| 5 | Look at the raw HTTP traffic with curl to *see* the difference | `scripts/wire-demo.sh` |
| 6 | Plain-Java client (JDK `HttpClient` only, no Spring/SDK) that implements both transports by hand | `mcp-raw-client/` |
| 7 | REST chat API for chatbot consumers: Claude answers and calls the MCP tools over the transport you pick | `mcp-chat-api/` |

The transport is chosen by one property: `spring.ai.mcp.server.protocol=SSE | STREAMABLE`
(the third option, `STATELESS`, is Streamable HTTP without sessions).

## Run it

```bash
mvn -DskipTests package
java -jar mcp-server/target/mcp-server-0.0.1-SNAPSHOT.jar --spring.profiles.active=sse         # terminal 1
java -jar mcp-server/target/mcp-server-0.0.1-SNAPSHOT.jar --spring.profiles.active=streamable  # terminal 2
java -jar mcp-client/target/mcp-client-0.0.1-SNAPSHOT.jar                                      # terminal 3
./scripts/wire-demo.sh                                                                         # raw HTTP view
java -jar mcp-raw-client/target/mcp-raw-client-0.0.1-SNAPSHOT.jar                              # plain-Java client
ANTHROPIC_API_KEY=... java -jar mcp-chat-api/target/mcp-chat-api-0.0.1-SNAPSHOT.jar            # chat API on :8080
```

### Chat API (`mcp-chat-api`, port 8080)
This is a Spring Boot REST service for chatbot-style consumers. For each message, a Spring AI `ChatClient` backed by
Claude gets the MCP tools of **one** connection only, so every tool call goes over the transport the caller chose.
Both MCP servers must be running before the API starts.

| Endpoint | Body | What it does |
|---|---|---|
| `GET /api/transports` | none | Negotiated protocol version and tool list for each transport (discovery/health) |
| `POST /api/chat` | `{"message", "transport": "sse\|streamable", "conversationId"?}` | Chat over one transport. `conversationId` keeps multi-turn memory |
| `POST /api/chat/compare` | `{"message"}` | Sends the same message over both transports and returns the results side by side |

```bash
curl localhost:8080/api/transports
curl -XPOST localhost:8080/api/chat -H 'Content-Type: application/json' \
  -d '{"message":"What is 2+3, and what time is it on the server?","transport":"sse"}'
curl -XPOST localhost:8080/api/chat/compare -H 'Content-Type: application/json' \
  -d '{"message":"What time is it on the server?"}'
```
Each response includes `protocolVersion`, the `reply`, and `toolCalls` (tool, args, result, `latencyMs`), so you can
see which transport did the work. An unknown transport returns 400, and an MCP or LLM failure returns 502.

### Plain-Java client (`mcp-raw-client`)
`RawMcpClient.java` runs the same MCP conversation (initialize → initialized → tools/list → tools/call)
through two hand-written transports:

- `SseTransport` opens `GET /sse` once and reads it on a background thread. It learns the POST URL from the
  `endpoint` event, then POSTs each message. Each POST returns an empty body, and the reply turns up on the
  stream. It is matched back to its request by JSON-RPC `id` through a map of `CompletableFuture`s.
  (In the run, replies often arrived on the stream *before* the POST returned.)
- `StreamableHttpTransport` POSTs each message to `/mcp` with `Accept: application/json, text/event-stream`
  and reads the reply from the same response, which can be plain JSON or a short SSE stream. It stores
  `Mcp-Session-Id` and sends `DELETE` at the end.

The SSE side needs a background reader thread and request/response matching. The Streamable side is a plain request/response loop.

Client output (abridged):
```
Client : spring-ai-mcp-client - sse-server
Server : demo-mcp-server (protocol version negotiated: 2024-11-05)
serverTime -> "... (served over SSE transport)"
Client : spring-ai-mcp-client - streamable-server
Server : demo-mcp-server (protocol version negotiated: 2025-06-18)
serverTime -> "... (served over STREAMABLE transport)"
```

## What the wire demo shows

### Legacy HTTP+SSE (MCP spec 2024-11-05)
```
GET  /sse                          -> long-lived stream stays open
     <- event:endpoint  data:/mcp/message?sessionId=abc
POST /mcp/message?sessionId=abc    -> HTTP 200, EMPTY body
     <- event:message   data:{"id":1,"result":...}   (arrives on the GET stream!)
```
Requests and responses travel on **different HTTP connections**. The client must keep the
GET stream open the whole time and match each reply to its request by the JSON-RPC `id`.

### Streamable HTTP (MCP spec 2025-03-26 and later)
```
POST /mcp  initialize              -> 200, header Mcp-Session-Id: xyz, JSON body with result
POST /mcp  tools/call  (+ session) -> 200, reply in THIS response (JSON or a short SSE stream)
DELETE /mcp (+ session)            -> session closed
```
There is one endpoint, and each response comes back on the same request. SSE is only used *inside*
a response, when the server wants to stream (progress, notifications, then the result).

## Differences at a glance

| | HTTP+SSE (legacy) | Streamable HTTP |
|---|---|---|
| Spec status | Deprecated since 2025-03-26 | Current standard |
| Endpoints | 2 (`GET /sse` + `POST /message`) | 1 (`/mcp`: POST, optional GET, DELETE) |
| Where replies arrive | Always on the separate long-lived SSE stream | In the POST response (JSON or SSE) |
| Connection held open | Always, for the whole session | Only while a response is streaming |
| Session id | Query param from the `endpoint` event | `Mcp-Session-Id` header |
| Session end | Drop the connection | Explicit `DELETE` |
| Resumability | Lost on disconnect | SSE event `id` + `Last-Event-ID` to resume |
| Stateless option | No | Yes (`protocol=STATELESS`) |
| Load balancers / serverless | Hard: sticky sessions, long connections | Easy: plain request/response |
| Spring AI property | `protocol=SSE` | `protocol=STREAMABLE` |

**Takeaway:** use Streamable HTTP for new servers. Keep SSE only for older clients that don't support Streamable HTTP yet.
In a Spring AI client, switching is just a config change, from
`spring.ai.mcp.client.sse.connections.*` to `spring.ai.mcp.client.streamable-http.connections.*`.
