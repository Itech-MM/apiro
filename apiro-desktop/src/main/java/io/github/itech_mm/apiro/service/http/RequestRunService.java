package io.github.itech_mm.apiro.service.http;

import io.github.itech_framework.api_client.utils.CancelToken;
import io.github.itech_framework.core.annotations.components.levels.Service;
import io.github.itech_framework.core.annotations.dependency.Use;
import io.github.itech_framework.core.annotations.methods.PreDestroy;
import io.github.itech_mm.apiro.service.mock.MockTransport;
import io.github.itech_mm.apiro.service.mock.MockState;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.service.http.RequestPreparer.PreparedRequest;
import io.github.itech_mm.apiro.service.settings.AppSettings;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableSet;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Function;

@Service
public class RequestRunService {

    private static final int SEND_THREADS = 16;

    private final ObservableSet<String> running = FXCollections.observableSet();
    private final ObservableSet<String> runningView = FXCollections.unmodifiableObservableSet(running);
    private final Map<String, CancelToken> tokens = new ConcurrentHashMap<>();
    private final Map<String, Long> started = new ConcurrentHashMap<>();
    private final Map<String, Result> results = new ConcurrentHashMap<>();
    private final ExecutorService pool = createPool();
    private final MockState mockState = new MockState();

    @Use
    private RequestExecutor executor;

    @Use
    private AppSettings appSettings;

    public record Result(SendOutcome outcome, List<String> unresolved) {
    }

    public ObservableSet<String> runningIds() {
        return runningView;
    }

    public boolean isRunning(String requestId) {
        return requestId != null && running.contains(requestId);
    }

    public long startedNanos(String requestId) {
        return started.getOrDefault(requestId, System.nanoTime());
    }

    public Optional<Result> lastResult(String requestId) {
        return requestId == null ? Optional.empty() : Optional.ofNullable(results.get(requestId));
    }

    public void remember(String requestId, SendOutcome outcome, List<String> unresolved) {
        if (requestId != null) {
            results.put(requestId, new Result(outcome, unresolved == null ? List.of() : List.copyOf(unresolved)));
        }
    }

    public void forget(String requestId) {
        if (requestId != null) {
            results.remove(requestId);
            started.remove(requestId);
        }
    }

    public boolean run(String requestId, RequestTransport transport, PreparedRequest request,
                       Consumer<SendOutcome> onFinished) {
        if (requestId == null) {
            return false;
        }
        CancelToken token = new CancelToken();
        if (tokens.putIfAbsent(requestId, token) != null) {
            return false;
        }
        results.remove(requestId);
        started.put(requestId, System.nanoTime());
        running.add(requestId);
        boolean sslVerification = appSettings == null || appSettings.isSslVerification();
        boolean cookiesEnabled = appSettings == null || appSettings.isCookiesEnabled();
        try {
            CompletableFuture.supplyAsync(() -> transport.send(request, token, sslVerification, cookiesEnabled), pool)
                    .whenComplete((outcome, error) -> Platform.runLater(
                            () -> finish(requestId, token, outcome != null ? outcome : failure(error),
                                    request.unresolved(), onFinished)));
        } catch (RejectedExecutionException error) {
            finish(requestId, token, failure(error), request.unresolved(), onFinished);
        }
        return true;
    }

    public boolean runSteps(String requestId, RequestTransport transport, Function<Function<PreparedRequest, SendOutcome>, Result> steps,
                            Consumer<SendOutcome> onFinished) {
        if (requestId == null) {
            return false;
        }
        CancelToken token = new CancelToken();
        if (tokens.putIfAbsent(requestId, token) != null) {
            return false;
        }
        results.remove(requestId);
        started.put(requestId, System.nanoTime());
        running.add(requestId);
        boolean sslVerification = appSettings == null || appSettings.isSslVerification();
        boolean cookiesEnabled = appSettings == null || appSettings.isCookiesEnabled();
        Function<PreparedRequest, SendOutcome> sender =
                request -> transport.send(request, token, sslVerification, cookiesEnabled);
        try {
            CompletableFuture.supplyAsync(() -> steps.apply(sender), pool)
                    .whenComplete((result, error) -> Platform.runLater(() -> finish(requestId, token,
                            result != null ? result.outcome() : failure(error),
                            result != null ? result.unresolved() : List.of(), onFinished)));
        } catch (RejectedExecutionException error) {
            finish(requestId, token, failure(error), List.of(), onFinished);
        }
        return true;
    }

    public RequestTransport transport(Project project, String environmentId) {
        return MockTransport.select(project, environmentId, executor, mockState);
    }

    public void cancel(String requestId) {
        if (requestId == null) {
            return;
        }
        CancelToken token = tokens.get(requestId);
        if (token != null) {
            token.cancel();
        }
    }

    public void cancelAll() {
        tokens.values().forEach(CancelToken::cancel);
    }

    @PreDestroy
    public void shutdown() {
        cancelAll();
        pool.shutdownNow();
    }

    private void finish(String requestId, CancelToken token, SendOutcome outcome, List<String> unresolved,
                        Consumer<SendOutcome> onFinished) {
        tokens.remove(requestId, token);
        if (started.containsKey(requestId)) {
            remember(requestId, outcome, unresolved);
        }
        try {
            onFinished.accept(outcome);
        } finally {
            running.remove(requestId);
        }
    }

    private static SendOutcome failure(Throwable error) {
        Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
        String message = cause == null || cause.getMessage() == null
                ? (cause == null ? "Unknown error" : cause.getClass().getSimpleName())
                : cause.getMessage();
        return new SendOutcome.Failed(FailureKind.OTHER, message);
    }

    private static ExecutorService createPool() {
        AtomicInteger counter = new AtomicInteger();
        ThreadPoolExecutor created = new ThreadPoolExecutor(SEND_THREADS, SEND_THREADS, 30, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(), runnable -> {
                    Thread thread = new Thread(runnable, "apiro-send-" + counter.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                });
        created.allowCoreThreadTimeOut(true);
        return created;
    }
}