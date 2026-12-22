package ru.vladlenblch.labs_work.model;

public enum ImportStatus {
    PROCESSING("Выполняется"), SUCCESS("Успешно"), FAILED("Ошибка");

    private final String label;
    ImportStatus(String label) { this.label = label; }
    public String getLabel() { return label; }
}
