package io.github.itech_mm.apiro.service.mock;

import com.google.gson.JsonObject;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.itech_framework.api_client.utils.CancelToken;
import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.FormPart;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.ResponseData;
import io.github.itech_mm.apiro.service.http.FailureKind;
import io.github.itech_mm.apiro.service.http.RequestPreparer.PreparedRequest;
import io.github.itech_mm.apiro.service.http.SendOutcome;
import io.github.itech_mm.apiro.service.variables.VariableResolver;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class MockHttpServer implements AutoCloseable {
    public static final String DEFAULT_HOST = "127.0.0.1";
    public static final int DEFAULT_PORT = 9000;
    private static final int DEFAULT_MAX_LOGS = 200;
    private static final Pattern CHARSET_PATTERN = Pattern.compile("charset=\"?([^;\"\\s]+)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern BOUNDARY_PATTERN = Pattern.compile("boundary=\"?([^;\"\\s]+)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern FIELD_NAME_PATTERN = Pattern.compile("\\bname=\"([^\"]*)\"");
    private static final Pattern FILENAME_PATTERN = Pattern.compile("\\bfilename=\"([^\"]*)\"");

    private record Snapshot(MockEngine engine, int enabledRuleCount) {
    }

    private final String host;
    private final int configuredPort;
    private final boolean cors;
    private final int maxLogs;
    private final MockState state = new MockState();
    private final AtomicReference<Snapshot> snapshot = new AtomicReference<>(
            new Snapshot(new MockEngine(List.of(), "", UnaryOperator.identity(), state), 0));
    private final CopyOnWriteArrayList<Consumer<MockServerLog>> listeners = new CopyOnWriteArrayList<>();
    private final Deque<MockServerLog> logs = new ArrayDeque<>();
    private final AtomicLong hitCount = new AtomicLong();
    private final AtomicBoolean running = new AtomicBoolean();
    private final Object lifecycleLock = new Object();
    private HttpServer server;
    private ExecutorService executor;
    private volatile int boundPort = -1;

    public MockHttpServer() {
        this(DEFAULT_HOST, DEFAULT_PORT, false);
    }

    public MockHttpServer(String host, int port, boolean cors) {
        this(host, port, cors, DEFAULT_MAX_LOGS);
    }

    public MockHttpServer(String host, int port, boolean cors, int maxLogs) {
        this.host = host == null || host.isBlank() ? DEFAULT_HOST : host.trim();
        this.configuredPort = Math.max(0, port);
        this.cors = cors;
        this.maxLogs = Math.max(1, maxLogs);
    }

    public int start() throws IOException {
        synchronized (lifecycleLock) {
            if (running.get() && server != null) {
                return boundPort;
            }
            HttpServer created = HttpServer.create(
                    new InetSocketAddress(InetAddress.getByName(host), configuredPort), 0);
            AtomicInteger threadIndex = new AtomicInteger(1);
            ExecutorService pool = Executors.newCachedThreadPool(runnable -> {
                Thread thread = new Thread(runnable, "apiro-mock-server-" + threadIndex.getAndIncrement());
                thread.setDaemon(true);
                return thread;
            });
            created.setExecutor(pool);
            created.createContext("/", this::handle);
            created.start();
            this.server = created;
            this.executor = pool;
            this.boundPort = created.getAddress().getPort();
            this.running.set(true);
            return this.boundPort;
        }
    }

    public void stop() {
        synchronized (lifecycleLock) {
            running.set(false);
            if (server != null) {
                server.stop(0);
                server = null;
            }
            if (executor != null) {
                executor.shutdownNow();
                executor = null;
            }
            boundPort = -1;
        }
    }

    @Override
    public void close() {
        stop();
    }

    public boolean isRunning() {
        return running.get();
    }

    public String host() {
        return host;
    }

    public int port() {
        return boundPort > 0 ? boundPort : configuredPort;
    }

    public String baseUrl() {
        String displayHost = ("0.0.0.0".equals(host) || "::".equals(host)) ? DEFAULT_HOST : host;
        return "http://" + displayHost + ":" + port();
    }

    public int enabledRuleCount() {
        return snapshot.get().enabledRuleCount();
    }

    public long hitCount() {
        return hitCount.get();
    }

    public List<MockServerLog> recentLogs() {
        synchronized (logs) {
            return List.copyOf(logs);
        }
    }

    public void clearLogs() {
        synchronized (logs) {
            logs.clear();
        }
        hitCount.set(0L);
    }

    public void resetState() {
        state.reset();
    }

    public void addListener(Consumer<MockServerLog> listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    public void removeListener(Consumer<MockServerLog> listener) {
        if (listener != null) {
            listeners.remove(listener);
        }
    }

    public void update(Project project, String environmentId) {
        if (project == null) {
            update(List.of(), "", UnaryOperator.identity());
            return;
        }
        String envId = environmentId == null ? "" : environmentId;
        VariableResolver resolver = VariableResolver.forItem(project, envId, "");
        String baseUrl = resolver.value("baseUrl").map(resolver::resolve).orElse("");
        update(project.mocks(), baseUrl, resolver::resolve);
    }

    public void update(List<MockRule> rules, String baseUrl, UnaryOperator<String> resolver) {
        List<MockRule> safeRules = rules == null ? List.of() : List.copyOf(rules);
        int enabled = (int) safeRules.stream().filter(Objects::nonNull).filter(MockRule::enabled).count();
        MockEngine engine = new MockEngine(safeRules, baseUrl == null ? "" : baseUrl,
                resolver == null ? UnaryOperator.identity() : resolver, state);
        snapshot.set(new Snapshot(engine, enabled));
    }

    private void handle(HttpExchange exchange) throws IOException {
        long started = System.nanoTime();
        String methodName = exchange.getRequestMethod() == null
                ? "GET"
                : exchange.getRequestMethod().toUpperCase(Locale.ROOT);
        URI uri = exchange.getRequestURI();
        String path = uri != null && uri.getRawPath() != null ? uri.getRawPath() : "/";
        String requestTarget = path + (uri != null && uri.getRawQuery() != null ? "?" + uri.getRawQuery() : "");

        HttpMethod method;
        try {
            method = HttpMethod.valueOf(methodName);
        } catch (IllegalArgumentException error) {
            drain(exchange);
            JsonObject body = new JsonObject();
            body.addProperty("error", "Unsupported HTTP method");
            body.addProperty("method", methodName);
            record(new MockServerLog(System.currentTimeMillis(), methodName, path, 405, elapsed(started), "",
                    false, "Unsupported HTTP method"));
            writeResponse(exchange, 405, List.of(KeyValue.of("Content-Type", "application/json")),
                    body.toString(), false);
            return;
        }

        List<KeyValue> requestHeaders = readHeaders(exchange.getRequestHeaders());
        String contentType = firstHeaderValue(requestHeaders, "Content-Type");
        byte[] rawBody = exchange.getRequestBody().readAllBytes();
        RequestBody body = parseBody(rawBody, contentType);
        PreparedRequest prepared = new PreparedRequest(method, requestTarget, requestHeaders, body, null, List.of());

        MockEngine engine = snapshot.get().engine();
        if (cors && method == HttpMethod.OPTIONS && engine.find(prepared).isEmpty()) {
            record(new MockServerLog(System.currentTimeMillis(), methodName, path, 204, elapsed(started),
                    "CORS preflight", false, ""));
            writeResponse(exchange, 204, List.of(), "", true);
            return;
        }

        SendOutcome outcome = engine.respond(prepared, new CancelToken());
        if (outcome instanceof SendOutcome.Done done) {
            ResponseData response = done.result().response();
            String ruleName = done.result().mockRuleName();
            boolean matched = !ruleName.isBlank();
            boolean skipBody = method == HttpMethod.HEAD;
            record(new MockServerLog(System.currentTimeMillis(), methodName, path, response.status(),
                    elapsed(started), ruleName, matched, ""));
            writeResponse(exchange, response.status(), response.headers(), response.body(), skipBody);
            return;
        }

        if (outcome instanceof SendOutcome.Failed failed) {
            FailureKind kind = failed.kind();
            if (kind == FailureKind.CONNECTION || kind == FailureKind.TIMEOUT) {
                record(new MockServerLog(System.currentTimeMillis(), methodName, path, 0, elapsed(started), "",
                        false, failed.message()));
                exchange.close();
                return;
            }
            JsonObject errorBody = new JsonObject();
            errorBody.addProperty("error", failed.message());
            errorBody.addProperty("failure", kind.name().toLowerCase(Locale.ROOT));
            record(new MockServerLog(System.currentTimeMillis(), methodName, path, 502, elapsed(started), "",
                    false, failed.message()));
            writeResponse(exchange, 502, List.of(KeyValue.of("Content-Type", "application/json")),
                    errorBody.toString(), method == HttpMethod.HEAD);
            return;
        }

        record(new MockServerLog(System.currentTimeMillis(), methodName, path, 0, elapsed(started), "", false,
                "Cancelled"));
        exchange.close();
    }

    private void drain(HttpExchange exchange) {
        try {
            exchange.getRequestBody().readAllBytes();
        } catch (IOException ignored) {
        }
    }

    private void writeResponse(HttpExchange exchange, int status, List<KeyValue> headers, String body, boolean skipBody)
            throws IOException {
        Headers responseHeaders = exchange.getResponseHeaders();
        for (KeyValue header : headers) {
            if (!header.enabled() || header.key().isBlank()) {
                continue;
            }
            String key = header.key().trim();
            if (key.equalsIgnoreCase("Content-Length") || key.equalsIgnoreCase("Transfer-Encoding")) {
                continue;
            }
            responseHeaders.add(key, header.value());
        }
        if (cors) {
            setHeaderIfAbsent(responseHeaders, "Access-Control-Allow-Origin", "*");
            setHeaderIfAbsent(responseHeaders, "Access-Control-Allow-Methods",
                    "GET, POST, PUT, PATCH, DELETE, HEAD, OPTIONS");
            setHeaderIfAbsent(responseHeaders, "Access-Control-Allow-Headers", "*");
            setHeaderIfAbsent(responseHeaders, "Access-Control-Max-Age", "86400");
        }
        byte[] bytes = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
        boolean noBody = skipBody || status == 204 || status == 304 || bytes.length == 0;
        exchange.sendResponseHeaders(status, noBody ? -1L : bytes.length);
        if (!noBody) {
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        } else {
            exchange.close();
        }
    }

    private static void setHeaderIfAbsent(Headers headers, String name, String value) {
        for (String existing : headers.keySet()) {
            if (existing.equalsIgnoreCase(name)) {
                return;
            }
        }
        headers.set(name, value);
    }

    private void record(MockServerLog entry) {
        hitCount.incrementAndGet();
        synchronized (logs) {
            logs.addFirst(entry);
            while (logs.size() > maxLogs) {
                logs.removeLast();
            }
        }
        for (Consumer<MockServerLog> listener : listeners) {
            try {
                listener.accept(entry);
            } catch (RuntimeException ignored) {
            }
        }
    }

    private static List<KeyValue> readHeaders(Headers raw) {
        List<KeyValue> headers = new ArrayList<>();
        if (raw == null) {
            return headers;
        }
        for (Map.Entry<String, List<String>> entry : raw.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) {
                continue;
            }
            for (String value : entry.getValue()) {
                headers.add(KeyValue.of(entry.getKey(), value == null ? "" : value));
            }
        }
        return headers;
    }

    private static String firstHeaderValue(List<KeyValue> headers, String name) {
        for (KeyValue header : headers) {
            if (header.enabled() && header.key().equalsIgnoreCase(name)) {
                return header.value();
            }
        }
        return "";
    }

    static RequestBody parseBody(byte[] rawBytes, String contentType) {
        if (rawBytes == null || rawBytes.length == 0) {
            return RequestBody.none();
        }
        String ct = contentType == null ? "" : contentType.trim();
        String lower = ct.toLowerCase(Locale.ROOT);
        Charset charset = charsetOf(ct);
        if (lower.startsWith("application/x-www-form-urlencoded")) {
            String raw = new String(rawBytes, charset);
            List<KeyValue> form = parseForm(raw, charset);
            return new RequestBody(BodyType.FORM, "", ct, charset.name(), form, null, null);
        }
        if (lower.startsWith("multipart/form-data")) {
            String boundary = boundaryOf(ct);
            if (!boundary.isEmpty()) {
                List<FormPart> parts = parseMultipart(rawBytes, boundary, charset);
                if (!parts.isEmpty()) {
                    return new RequestBody(BodyType.MULTIPART, "", ct, charset.name(), null, parts, null);
                }
            }
        }
        String text = new String(rawBytes, charset);
        BodyType type;
        if (lower.contains("application/json") || lower.contains("+json")) {
            type = BodyType.JSON;
        } else if (lower.contains("application/xml") || lower.contains("text/xml") || lower.contains("+xml")) {
            type = BodyType.XML;
        } else if (lower.contains("text/html")) {
            type = BodyType.HTML;
        } else {
            type = BodyType.TEXT;
        }
        return new RequestBody(type, text, ct, charset.name(), null, null, null);
    }

    private static Charset charsetOf(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            return StandardCharsets.UTF_8;
        }
        Matcher matcher = CHARSET_PATTERN.matcher(contentType);
        if (matcher.find()) {
            try {
                return Charset.forName(matcher.group(1).trim());
            } catch (IllegalArgumentException ignored) {
            }
        }
        return StandardCharsets.UTF_8;
    }

    private static String boundaryOf(String contentType) {
        Matcher matcher = BOUNDARY_PATTERN.matcher(contentType);
        return matcher.find() ? matcher.group(1).trim() : "";
    }

    private static List<KeyValue> parseForm(String raw, Charset charset) {
        List<KeyValue> fields = new ArrayList<>();
        if (raw == null || raw.isEmpty()) {
            return fields;
        }
        for (String pair : raw.split("&")) {
            if (pair.isEmpty()) {
                continue;
            }
            int equals = pair.indexOf('=');
            String key = equals < 0 ? pair : pair.substring(0, equals);
            String value = equals < 0 ? "" : pair.substring(equals + 1);
            fields.add(KeyValue.of(decodeUrl(key, charset), decodeUrl(value, charset)));
        }
        return fields;
    }

    private static List<FormPart> parseMultipart(byte[] bytes, String boundary, Charset charset) {
        List<FormPart> parts = new ArrayList<>();
        String content = new String(bytes, StandardCharsets.ISO_8859_1);
        String delimiter = "--" + boundary;
        String[] segments = content.split(Pattern.quote(delimiter));
        for (String segment : segments) {
            if (segment.isEmpty() || segment.startsWith("--")) {
                continue;
            }
            String section = segment;
            if (section.startsWith("\r\n")) {
                section = section.substring(2);
            } else if (section.startsWith("\n")) {
                section = section.substring(1);
            }
            int headerEnd = section.indexOf("\r\n\r\n");
            int separatorLen = 4;
            if (headerEnd < 0) {
                headerEnd = section.indexOf("\n\n");
                separatorLen = 2;
            }
            if (headerEnd < 0) {
                continue;
            }
            String headersBlock = section.substring(0, headerEnd);
            String bodyBlock = section.substring(headerEnd + separatorLen);
            if (bodyBlock.endsWith("\r\n")) {
                bodyBlock = bodyBlock.substring(0, bodyBlock.length() - 2);
            } else if (bodyBlock.endsWith("\n")) {
                bodyBlock = bodyBlock.substring(0, bodyBlock.length() - 1);
            }
            Matcher nameMatcher = FIELD_NAME_PATTERN.matcher(headersBlock);
            if (!nameMatcher.find()) {
                continue;
            }
            String name = nameMatcher.group(1);
            Matcher fileMatcher = FILENAME_PATTERN.matcher(headersBlock);
            if (fileMatcher.find()) {
                parts.add(FormPart.file(name, fileMatcher.group(1)));
            } else {
                String value = new String(bodyBlock.getBytes(StandardCharsets.ISO_8859_1), charset);
                parts.add(FormPart.text(name, value));
            }
        }
        return parts;
    }

    private static String decodeUrl(String value, Charset charset) {
        try {
            return URLDecoder.decode(value, charset);
        } catch (IllegalArgumentException error) {
            return value;
        }
    }

    private static long elapsed(long started) {
        return Math.max(0L, (System.nanoTime() - started) / 1_000_000L);
    }
}
