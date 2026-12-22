package ru.vladlenblch.labs_work.service;

import jakarta.persistence.OptimisticLockException;

public final class ConcurrentChanges {
    private ConcurrentChanges() { }

    public static String message(RuntimeException error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof OptimisticLockException)
                return "Данные изменены другим пользователем. Обновите страницу и повторите действие";
        }
        return error.getMessage();
    }
}
