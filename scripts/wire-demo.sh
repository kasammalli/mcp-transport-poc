#!/usr/bin/env bash
# Shows the raw HTTP difference between the two MCP transports.
# Prerequisite: both servers running (SSE on 8081, Streamable HTTP on 8082).
set -u
INIT='{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"PROTOCOL","capabilities":{},"clientInfo":{"name":"curl","version":"1"}}}'
INITED='{"jsonrpc":"2.0","method":"notifications/initialized"}'
CALL='{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"add","arguments":{"a":2,"b":3}}}'
STREAM_LOG=$(mktemp)

echo "################ 1) Legacy HTTP+SSE (port 8081) ################"
echo "--> GET /sse   (long-lived stream; server pushes ALL responses here)"
curl -sN localhost:8081/sse > "$STREAM_LOG" &
SSE_PID=$!
sleep 1
ENDPOINT=$(grep -m1 '^data:' "$STREAM_LOG" | sed 's/^data://')
echo "<-- first SSE event tells us where to POST:"; cat "$STREAM_LOG"
echo
for BODY in "${INIT/PROTOCOL/2024-11-05}" "$INITED" "$CALL"; do
  echo "--> POST $ENDPOINT  $BODY"
  curl -s -o /dev/null -w "<-- HTTP %{http_code}, body: (empty - reply arrives on the SSE stream)\n" \
       -H 'Content-Type: application/json' -d "$BODY" "localhost:8081$ENDPOINT"
done
sleep 1
echo; echo "<-- Everything the GET /sse stream received:"; cat "$STREAM_LOG"
kill $SSE_PID 2>/dev/null; wait $SSE_PID 2>/dev/null

echo; echo
echo "################ 2) Streamable HTTP (port 8082) ################"
H='-H Content-Type:application/json -H Accept:application/json,text/event-stream'
echo "--> POST /mcp initialize"
SID=$(curl -s -D - $H -d "${INIT/PROTOCOL/2025-06-18}" localhost:8082/mcp | tee /dev/stderr \
      | grep -i '^mcp-session-id:' | awk '{print $2}' | tr -d '\r')
echo; echo "    (session id from response header: $SID)"
echo "--> POST /mcp notifications/initialized"
curl -s -o /dev/null -w "<-- HTTP %{http_code}\n" $H -H "Mcp-Session-Id: $SID" -d "$INITED" localhost:8082/mcp
echo "--> POST /mcp tools/call   (reply comes back in THIS response body)"
curl -s -i $H -H "Mcp-Session-Id: $SID" -d "$CALL" localhost:8082/mcp
echo; echo "--> DELETE /mcp  (explicit session termination - no equivalent in HTTP+SSE)"
curl -s -o /dev/null -w "<-- HTTP %{http_code}\n" -X DELETE -H "Mcp-Session-Id: $SID" localhost:8082/mcp
rm -f "$STREAM_LOG"
