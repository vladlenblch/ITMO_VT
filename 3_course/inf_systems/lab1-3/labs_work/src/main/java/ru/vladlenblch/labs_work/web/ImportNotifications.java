package ru.vladlenblch.labs_work.web;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.event.TransactionPhase;
import jakarta.faces.event.WebsocketEvent;
import jakarta.faces.push.Push;
import jakarta.faces.push.PushContext;
import jakarta.inject.Inject;
import ru.vladlenblch.labs_work.model.ImportOperation;

@ApplicationScoped
public class ImportNotifications {
    @Inject @Push(channel = "imports") private PushContext socket;

    public void changed(@Observes(during = TransactionPhase.AFTER_SUCCESS) ImportOperation operation) {
        var owner = operation.getUser();
        socket.send("refresh", owner.getLogin());
        if (!owner.isAdmin()) socket.send("refresh", "admin");
    }

    public void connected(@Observes @WebsocketEvent.Opened WebsocketEvent event) {
        if ("imports".equals(event.getChannel())) socket.send("refresh", event.<String>getUser());
    }
}
