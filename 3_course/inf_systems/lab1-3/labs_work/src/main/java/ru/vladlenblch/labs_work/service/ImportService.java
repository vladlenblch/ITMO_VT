package ru.vladlenblch.labs_work.service;

import jakarta.annotation.Resource;
import jakarta.enterprise.concurrent.ManagedExecutorService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.json.*;
import jakarta.json.stream.JsonParser;
import ru.vladlenblch.labs_work.model.AppUser;
import ru.vladlenblch.labs_work.model.ImportOperation;
import ru.vladlenblch.labs_work.model.ImportStatus;
import ru.vladlenblch.labs_work.storage.PostgresImportResource;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.logging.Level;
import java.util.logging.Logger;

import static java.util.concurrent.CompletableFuture.allOf;
import static java.util.concurrent.CompletableFuture.completedFuture;

@ApplicationScoped
public class ImportService {
    private static final Logger LOG = Logger.getLogger(ImportService.class.getName());
    @Inject private ImportHistoryService history;
    @Inject private ImportFileStorage storage;
    @Inject private PostgresImportResource postgres;
    @Resource(lookup = "java:comp/DefaultManagedExecutorService")
    private ManagedExecutorService executor;
    private final Set<Long> running = new HashSet<>();

    public long upload(InputStream input, String submittedName, AppUser user, String demo) throws IOException {
        byte[] file = input.readAllBytes();
        String name = submittedName == null ? "" : submittedName.replaceAll("\\p{Cntrl}", "").strip();
        ImportOperation operation;
        synchronized (running) {
            operation = history.start(user, name.isEmpty() ? "import.json" : name);
            running.add(operation.getId());
        }
        Long id = operation.getId();
        try {
            var prepared = prepare(id, operation.getObjectKey(), file, demo);
            coordinate(id, prepared.handle((result, error) -> error == null ? null : errorMessage(id, error)));
            return id;
        } catch (RejectedExecutionException e) {
            release(id);
            throw new IllegalStateException("Не удалось запустить импорт", e);
        }
    }

    private CompletableFuture<Void> prepare(Long id, String key, byte[] file, String demo) {
        var prepared = CompletableFuture.supplyAsync(() -> parse(file), executor)
                .thenCompose(rows -> allOf(
                        async(() -> storage.prepare(key, file)),
                        async(() -> postgres.prepare(key, rows, id))));
        if (demo == null || !Boolean.parseBoolean(System.getenv("LAB_IMPORT_TEST_FAILURES"))) return prepared;
        return prepared.thenRunAsync(() -> runDemo(id, demo), executor);
    }

    public void recover(Long id) {
        synchronized (running) {
            if (!running.add(id)) return;
        }
        coordinate(id, completedFuture("Импорт был прерван"));
    }

    private void coordinate(Long id, CompletableFuture<String> preparationError) {
        preparationError.thenComposeAsync(error -> decide(id, error), executor)
                .whenComplete((result, failure) -> {
                    release(id);
                    if (failure != null)
                        LOG.log(Level.WARNING, "Восстановление импорта " + id + " будет повторено", failure);
                });
    }

    private CompletableFuture<Void> decide(Long id, String error) {
        ImportOperation operation = history.find(id);
        if (operation == null || operation.getObjectKey() == null || operation.getStatus() == ImportStatus.SUCCESS)
            return completedFuture(null);

        if (history.decide(id, error == null)) return commit(operation);
        return rollback(operation, error == null ? "Импорт отменён" : error);
    }

    private CompletableFuture<Void> commit(ImportOperation operation) {
        Long id = operation.getId();
        String key = operation.getObjectKey();
        var file = async(() -> storage.commit(key));
        var database = operation.isDatabaseCommitted() ? completedFuture(null) : async(() -> postgres.commit(key));
        return allOf(file, database).thenRun(() -> history.finish(id, null));
    }

    private CompletableFuture<Void> rollback(ImportOperation operation, String reason) {
        Long id = operation.getId();
        String key = operation.getObjectKey();
        var file = async(() -> storage.rollback(key));
        var database = async(() -> postgres.rollback(key))
                .thenRun(() -> history.finish(id, reason));
        return allOf(file, database).thenRun(() -> history.clearFailedKey(id));
    }

    private CompletableFuture<Void> async(Runnable action) {
        try {
            return CompletableFuture.runAsync(action, executor);
        } catch (RejectedExecutionException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    private String errorMessage(Long id, Throwable error) {
        LOG.log(Level.WARNING, "Ошибка при импорте " + id, error);
        Throwable cause = error instanceof CompletionException ? error.getCause() : error;
        return cause.getMessage() == null ? "Ошибка импорта" : cause.getMessage();
    }

    private void release(Long id) {
        synchronized (running) {
            running.remove(id);
        }
    }

    private void runDemo(Long id, String demo) {
        if ("business".equals(demo)) throw new IllegalStateException("Демонстрационная ошибка импорта");
        if (!"pause".equals(demo)) return;
        LOG.info("LAB3: оба ресурса подготовлены для импорта " + id + ". Пауза 15 секунд перед решением");
        try { Thread.sleep(15_000); }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Импорт прерван", e);
        }
    }

    private JsonArray parse(byte[] file) {
        try (JsonParser parser = Json.createParser(new ByteArrayInputStream(file))) {
            if (!parser.hasNext() || parser.next() != JsonParser.Event.START_ARRAY)
                throw new IllegalArgumentException("Некорректный JSON: ожидается массив групп");
            JsonArray rows = parser.getArray();
            if (parser.hasNext()) throw new IllegalArgumentException("Некорректный JSON: лишние данные после массива групп");
            if (rows.isEmpty()) throw new IllegalArgumentException("Файл не содержит групп");
            return rows;
        } catch (JsonException e) {
            throw new IllegalArgumentException("Некорректный JSON: ожидается массив групп", e);
        }
    }
}
