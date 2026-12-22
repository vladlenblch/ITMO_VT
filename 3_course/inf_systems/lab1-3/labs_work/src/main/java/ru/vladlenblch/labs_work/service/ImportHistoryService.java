package ru.vladlenblch.labs_work.service;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Event;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import ru.vladlenblch.labs_work.model.*;
import ru.vladlenblch.labs_work.repository.ImportRepository;
import java.util.List;
import java.util.UUID;

@ApplicationScoped
@Transactional(Transactional.TxType.REQUIRES_NEW)
public class ImportHistoryService {
    @Inject private ImportRepository repository;
    @Inject private Event<ImportOperation> changed;

    public ImportOperation start(AppUser user, String fileName) {
        requireUser(user);
        ImportOperation operation = repository.start(user, fileName, "imports/" + UUID.randomUUID() + ".json");
        changed.fire(operation);
        return operation;
    }

    public void finish(Long id, String error) {
        ImportOperation operation = repository.lock(id);
        if (operation == null || operation.getStatus() != ImportStatus.PROCESSING) return;
        if (error == null) operation.succeed();
        else operation.fail(error);
        changed.fire(operation);
    }

    public ImportOperation find(Long id) { return repository.find(id); }

    public boolean decide(Long id, boolean commit) { return repository.decide(id, commit); }

    public List<Long> pendingCleanup() { return repository.pendingCleanup(); }

    public void clearFailedKey(Long id) { repository.clearFailedKey(id); }

    public ImportOperation downloadable(Long id, AppUser user) {
        if (id == null || user == null) return null;
        ImportOperation operation = repository.find(id);
        if (operation == null || operation.getStatus() != ImportStatus.SUCCESS || operation.getObjectKey() == null)
            return null;
        return user.isAdmin() || user.getId().equals(operation.getUser().getId()) ? operation : null;
    }

    public List<ImportOperation> history(AppUser user) {
        requireUser(user);
        return repository.history(user);
    }

    private void requireUser(AppUser user) {
        if (user == null) throw new IllegalArgumentException("Войдите в систему");
    }
}
