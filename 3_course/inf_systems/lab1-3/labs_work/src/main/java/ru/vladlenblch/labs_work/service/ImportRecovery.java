package ru.vladlenblch.labs_work.service;

import jakarta.ejb.Schedule;
import jakarta.ejb.Singleton;
import jakarta.ejb.TransactionAttribute;
import jakarta.ejb.TransactionAttributeType;
import jakarta.inject.Inject;
import java.util.logging.Level;
import java.util.logging.Logger;

@Singleton
@TransactionAttribute(TransactionAttributeType.NOT_SUPPORTED)
public class ImportRecovery {
    private static final Logger LOG = Logger.getLogger(ImportRecovery.class.getName());
    @Inject private ImportHistoryService history;
    @Inject private ImportService imports;

    @Schedule(hour = "*", minute = "*", second = "*/10", persistent = false)
    public void clean() {
        try {
            for (Long id : history.pendingCleanup()) imports.recover(id);
        } catch (RuntimeException e) {
            LOG.log(Level.WARNING, "Не удалось очистить прерванные импорты. Повторим позже", e);
        }
    }
}
