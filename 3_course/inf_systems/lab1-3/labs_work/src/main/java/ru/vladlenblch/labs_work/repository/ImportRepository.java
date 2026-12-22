package ru.vladlenblch.labs_work.repository;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import ru.vladlenblch.labs_work.model.*;
import java.util.List;

@ApplicationScoped
public class ImportRepository {
    @PersistenceContext(unitName = "studs")
    private EntityManager em;

    public ImportOperation start(AppUser user, String fileName, String objectKey) {
        ImportOperation operation = new ImportOperation(em.getReference(AppUser.class, user.getId()), fileName, objectKey);
        em.persist(operation);
        em.flush();
        return operation;
    }

    public ImportOperation find(Long id) {
        return em.find(ImportOperation.class, id);
    }

    public ImportOperation lock(Long id) {
        return em.find(ImportOperation.class, id, LockModeType.PESSIMISTIC_WRITE);
    }

    public List<Long> pendingCleanup() {
        return em.createQuery("""
                SELECT i.id FROM ImportOperation i
                WHERE i.objectKey IS NOT NULL AND i.status <> :success
                ORDER BY i.startedAt
                """, Long.class).setParameter("success", ImportStatus.SUCCESS)
                .setMaxResults(100).getResultList();
    }

    public boolean decide(Long id, boolean commit) {
        em.createNativeQuery("""
                INSERT INTO import_commit_decisions (operation_id, commit_decided)
                VALUES (?, ?) ON CONFLICT DO NOTHING
                """).setParameter(1, id).setParameter(2, commit).executeUpdate();
        return (Boolean) em.createNativeQuery("SELECT commit_decided FROM import_commit_decisions WHERE operation_id = ?")
                .setParameter(1, id).getSingleResult();
    }

    public void clearFailedKey(Long id) {
        em.createQuery("UPDATE ImportOperation i SET i.objectKey = null WHERE i.id = :id AND i.status = :failed")
                .setParameter("id", id).setParameter("failed", ImportStatus.FAILED).executeUpdate();
    }

    public List<ImportOperation> history(AppUser user) {
        String jpql = "SELECT i FROM ImportOperation i";
        if (!user.isAdmin()) jpql += " WHERE i.user.id = :userId";
        var query = em.createQuery(jpql + " ORDER BY i.id DESC", ImportOperation.class);
        if (!user.isAdmin()) query.setParameter("userId", user.getId());
        return query.getResultList();
    }
}
