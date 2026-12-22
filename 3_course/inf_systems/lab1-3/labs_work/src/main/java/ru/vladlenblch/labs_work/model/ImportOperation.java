package ru.vladlenblch.labs_work.model;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.io.Serializable;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

@Entity
@Table(name = "import_operations")
public class ImportOperation implements Serializable {
    private static final long serialVersionUID = 1L;

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    @NotNull
    private ImportStatus status = ImportStatus.PROCESSING;

    @ManyToOne(optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    @NotNull
    private AppUser user;

    @Column(name = "added_count")
    @PositiveOrZero
    private Integer addedCount;

    @Column(name = "db_count")
    private Integer dbCount;

    @Column(name = "file_name")
    private String fileName;

    @Column(name = "object_key")
    private String objectKey;

    @Column(name = "error_message")
    private String errorMessage;

    @Column(name = "started_at", nullable = false, updatable = false)
    private OffsetDateTime startedAt = OffsetDateTime.now(ZoneOffset.UTC);

    public ImportOperation() { }
    public ImportOperation(AppUser user, String fileName, String objectKey) {
        this.user = user;
        this.fileName = fileName;
        this.objectKey = objectKey;
    }
    public Long getId() { return id; }
    public ImportStatus getStatus() { return status; }
    public boolean isDatabaseCommitted() { return dbCount != null; }
    public void succeed() {
        if (dbCount == null) throw new IllegalStateException("Нет подтверждения PostgreSQL");
        addedCount = dbCount;
        dbCount = null;
        status = ImportStatus.SUCCESS;
    }
    public void fail(String reason) {
        status = ImportStatus.FAILED;
        errorMessage = reason;
    }
    public String getErrorMessage() { return errorMessage; }
    public AppUser getUser() { return user; }
    public Integer getAddedCount() { return addedCount; }
    public String getFileName() { return fileName; }
    public String getObjectKey() { return objectKey; }
}
