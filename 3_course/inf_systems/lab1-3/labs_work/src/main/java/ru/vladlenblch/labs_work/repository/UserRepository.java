package ru.vladlenblch.labs_work.repository;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import ru.vladlenblch.labs_work.model.AppUser;

@ApplicationScoped
public class UserRepository {
    @PersistenceContext(unitName = "studs")
    private EntityManager em;

    public AppUser find(String login) {
        return em.createQuery("SELECT u FROM AppUser u WHERE u.login = :login", AppUser.class)
                .setParameter("login", login).getResultList().stream().findFirst().orElse(null);
    }

    public AppUser create(String login) {
        AppUser user = new AppUser(login);
        em.persist(user);
        return user;
    }
}
