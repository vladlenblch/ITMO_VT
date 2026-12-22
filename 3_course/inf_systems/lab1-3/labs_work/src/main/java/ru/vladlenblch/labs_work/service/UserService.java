package ru.vladlenblch.labs_work.service;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import ru.vladlenblch.labs_work.model.AppUser;
import ru.vladlenblch.labs_work.repository.UserRepository;

@ApplicationScoped
public class UserService {
    @Inject private UserRepository repository;

    @Transactional
    public AppUser login(String login) {
        if (login == null || login.isBlank()) throw new IllegalArgumentException("Укажите логин");
        login = login.trim();
        AppUser user = repository.find(login);
        return user == null ? repository.create(login) : user;
    }
}
