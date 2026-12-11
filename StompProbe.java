import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * STOMP client that behaves like @stomp/stompjs: it sends heartbeats only if the
 * CONNECTED frame reports version 1.1 or 1.2.
 *
 * Usage: java StompProbe.java [url] [seconds]
 */
public class StompProbe {

    static final long START = System.nanoTime();
    static final ScheduledExecutorService heartbeats = Executors.newSingleThreadScheduledExecutor();

    static void log(String msg) {
        System.out.printf("%6.1fs %s%n", (System.nanoTime() - START) / 1e9, msg);
    }

    public static void main(String[] args) throws Exception {
        String url = args.length > 0 ? args[0] : "ws://localhost:8080/ws";
        int seconds = args.length > 1 ? Integer.parseInt(args[1]) : 60;
        CountDownLatch closed = new CountDownLatch(1);

        WebSocket ws = HttpClient.newHttpClient().newWebSocketBuilder()
                .subprotocols("v12.stomp", "v11.stomp", "v10.stomp")
                .buildAsync(URI.create(url), new Listener(closed))
                .join();

        ws.sendText("CONNECT\naccept-version:1.2,1.1,1.0\nheart-beat:10000,10000\n\n\0", true);
        log(">>> CONNECT accept-version:1.2,1.1,1.0 heart-beat:10000,10000");

        if (closed.await(seconds, TimeUnit.SECONDS)) {
            log("RESULT: session closed by the server");
        } else {
            log("RESULT: session still open after " + seconds + " s");
            ws.sendClose(WebSocket.NORMAL_CLOSURE, "").join();
        }
        heartbeats.shutdownNow();
    }

    static class Listener implements WebSocket.Listener {

        private final CountDownLatch closed;
        private final StringBuilder buffer = new StringBuilder();

        Listener(CountDownLatch closed) {
            this.closed = closed;
        }

        @Override
        public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
            buffer.append(data);
            if (last) {
                handle(ws, buffer.toString());
                buffer.setLength(0);
            }
            ws.request(1);
            return null;
        }

        private void handle(WebSocket ws, String frame) {
            if (frame.isBlank()) {
                log("<<< heartbeat");
                return;
            }
            String[] lines = frame.split("\n\n", 2)[0].split("\n");
            Map<String, String> headers = new HashMap<>();
            for (int i = 1; i < lines.length; i++) {
                String[] kv = lines[i].split(":", 2);
                if (kv.length == 2) {
                    headers.put(kv[0], kv[1]);
                }
            }
            log("<<< " + lines[0] + " " + headers);

            if (lines[0].equals("CONNECTED")) {
                String version = headers.get("version");
                if ("1.1".equals(version) || "1.2".equals(version)) {
                    log("    version " + version + ": client heartbeats on");
                    heartbeats.scheduleAtFixedRate(() -> {
                        ws.sendText("\n", true);
                        log(">>> heartbeat");
                    }, 10, 10, TimeUnit.SECONDS);
                } else {
                    log("    no version header: client heartbeats off (as in @stomp/stompjs)");
                }
                ws.sendText("SUBSCRIBE\nid:sub-0\ndestination:/topic/demo\n\n\0", true);
                log(">>> SUBSCRIBE /topic/demo");
            }
        }

        @Override
        public CompletionStage<?> onClose(WebSocket ws, int statusCode, String reason) {
            log("<<< WebSocket close " + statusCode);
            closed.countDown();
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public void onError(WebSocket ws, Throwable error) {
            log("error: " + error);
            closed.countDown();
        }
    }
}
