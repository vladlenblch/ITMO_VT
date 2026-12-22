package ru.vladlenblch.labs_work.repository;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import ru.vladlenblch.labs_work.storage.LogCacheStats;
import ru.vladlenblch.labs_work.model.Coordinates;
import ru.vladlenblch.labs_work.model.Location;
import ru.vladlenblch.labs_work.model.Person;
import ru.vladlenblch.labs_work.model.StudyGroup;

import java.util.List;

@ApplicationScoped
public class GroupRepository {
    static final String LOCK_UNIQUENESS = "SELECT 1 FROM pg_advisory_xact_lock(466468, 2)";

    @PersistenceContext(unitName = "studs")
    private EntityManager em;

    public void lockUniqueness() {
        em.createNativeQuery(LOCK_UNIQUENESS).getSingleResult();
    }

    public List<StudyGroup> all() {
        return em.createQuery("SELECT g FROM StudyGroup g ORDER BY g.id", StudyGroup.class).getResultList();
    }

    @LogCacheStats
    public StudyGroup findGroup(Integer id) {
        return em.find(StudyGroup.class, id);
    }

    @LogCacheStats
    public Coordinates findCoordinates(Long id) {
        return em.find(Coordinates.class, id);
    }

    @LogCacheStats
    public Location findLocation(Long id) {
        return em.find(Location.class, id);
    }

    public Person findPerson(Long id) {
        return em.find(Person.class, id);
    }

    public List<Coordinates> coordinates() {
        return em.createQuery("SELECT c FROM Coordinates c ORDER BY c.id", Coordinates.class).getResultList();
    }

    public List<Location> locations() {
        return em.createQuery("SELECT l FROM Location l ORDER BY l.id", Location.class).getResultList();
    }

    public List<Person> persons() {
        return em.createQuery("SELECT p FROM Person p ORDER BY p.id", Person.class).getResultList();
    }

    public Integer saveGroup(StudyGroup group) {
        if (group.getId() == null) em.persist(group);
        em.flush();
        return group.getId();
    }

    public void persist(Object value) {
        em.persist(value);
    }

    public void remove(StudyGroup group) {
        em.remove(group);
    }
}
