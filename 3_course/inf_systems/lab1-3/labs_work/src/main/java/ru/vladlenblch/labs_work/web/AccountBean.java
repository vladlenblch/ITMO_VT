package ru.vladlenblch.labs_work.web;

import jakarta.enterprise.context.SessionScoped;
import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.FacesContext;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import ru.vladlenblch.labs_work.model.AppUser;
import ru.vladlenblch.labs_work.service.UserService;
import java.io.Serializable;

@Named("account")
@SessionScoped
public class AccountBean implements Serializable {
    private static final long serialVersionUID = 1L;
    @Inject private UserService service;
    private String login;
    private AppUser user;

    public String getLogin() { return login; }
    public void setLogin(String login) { this.login = login; }
    public AppUser getUser() { return user; }
    public boolean isLoggedIn() { return user != null; }

    public String signIn() {
        try {
            user = service.login(login);
            return "/index?faces-redirect=true";
        } catch (RuntimeException e) {
            FacesContext.getCurrentInstance().addMessage(null,
                    new FacesMessage(FacesMessage.SEVERITY_ERROR, e.getMessage(), null));
            return null;
        }
    }

    public String signOut() {
        FacesContext.getCurrentInstance().getExternalContext().invalidateSession();
        return "/index?faces-redirect=true";
    }
}
