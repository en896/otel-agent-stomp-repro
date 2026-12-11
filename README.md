# OpenTelemetry Java agent breaks Spring STOMP over WebSocket

Minimal reproduction for the `spring-integration` instrumentation of the
[OpenTelemetry Java agent](https://github.com/open-telemetry/opentelemetry-java-instrumentation).

With Spring Integration enabled, the agent's global `TracingChannelInterceptor` is also registered on the
STOMP broker channels (`clientInboundChannel`, `clientOutboundChannel`, `brokerChannel`). It copies messages
with `MessageBuilder`, which drops the `StompHeaderAccessor`. With the simple broker the CONNECTED frame then
has no `version` header, a client like `@stomp/stompjs` sends no heartbeats, and the broker closes the session
after 3 × the heartbeat interval (ERROR `Session closed.`, WebSocket close 1002).

The app uses Spring Boot 4.2.0 (Spring Framework 7.1.0, Spring Integration 7.2.0) and the simple broker with
`heart-beat:10000,10000`. Spring Integration is enabled but not used, as in apps that use Spring Cloud Stream.

## Run

Requires JDK 17+.

```sh
./mvnw -q package
curl -LO https://repo1.maven.org/maven2/io/opentelemetry/javaagent/opentelemetry-javaagent/2.34.0/opentelemetry-javaagent-2.34.0.jar

# terminal 1: the app with the agent
export OTEL_TRACES_EXPORTER=none OTEL_METRICS_EXPORTER=none OTEL_LOGS_EXPORTER=none
java -javaagent:opentelemetry-javaagent-2.34.0.jar -jar target/app.jar

# terminal 2: a STOMP client that, like @stomp/stompjs, sends heartbeats only for version 1.1 or 1.2
java StompProbe.java
```

Compare with `java -jar target/app.jar` (no agent).

## Result

With the agent:

```
   0.5s <<< CONNECTED {heart-beat=10000,10000}
   0.5s     no version header: client heartbeats off (as in @stomp/stompjs)
  18.5s <<< heartbeat
  28.5s <<< heartbeat
  38.5s <<< ERROR {content-length=0, message=Session closed.}
  38.5s <<< WebSocket close 1002
```

Without the agent:

```
   0.6s <<< CONNECTED {heart-beat=10000,10000, version=1.2}
   0.6s     version 1.2: client heartbeats on
  50.6s RESULT: session still open after 50 s
```

| Run | CONNECTED | Session |
| --- | --- | --- |
| No agent | `version:1.2` | stays open |
| Agent 2.34.0 | no `version` | closed after ~39 s (1002) |
| Agent + `OTEL_INSTRUMENTATION_SPRING_INTEGRATION_ENABLED=false` | `version:1.2` | stays open |
| Agent + `OTEL_INSTRUMENTATION_SPRING_INTEGRATION_GLOBAL_CHANNEL_INTERCEPTOR_PATTERNS=!clientInboundChannel,!clientOutboundChannel,!brokerChannel,*` | `version:1.2` | stays open |

The app also logs the interceptors of each channel and whether an application interceptor on
`clientInboundChannel` still finds the `StompHeaderAccessor`. With the agent:

```
channel clientInboundChannel interceptors [UnsentDisconnectChannelInterceptor, TracingChannelInterceptor, AppInterceptor, ImmutableMessageChannelInterceptor]
app interceptor: CONNECT StompHeaderAccessor=found
app interceptor: DISCONNECT StompHeaderAccessor=MISSING
```

Note: `spring-integration-core` alone does not reproduce it on Spring Boot 4; Spring Integration must be enabled
(here through `spring-boot-starter-integration`).
