package ru.vladlenblch.labs_work.model;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import java.io.Serializable;

@Entity
@Table(name = "app_users")
public class AppUser implements Serializable {
    private static final long serialVersionUID = 1L;

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "login", nullable = false)
    @NotBlank(message = "Укажите логин")
    private String login;

    public AppUser() { }
    public AppUser(String login) { this.login = login; }
    public Long getId() { return id; }
    public String getLogin() { return login; }
    public boolean isAdmin() { return "admin".equals(login); }
}
