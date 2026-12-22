package ru.vladlenblch.labs_work.web;

import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.FacesContext;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.servlet.http.Part;
import ru.vladlenblch.labs_work.model.ImportOperation;
import ru.vladlenblch.labs_work.service.ImportHistoryService;
import ru.vladlenblch.labs_work.service.ImportService;
import java.io.IOException;
import java.io.Serializable;
import java.util.List;

@Named("imports")
@ViewScoped
public class ImportBean implements Serializable {
    private static final long serialVersionUID = 1L;
    private static final Object HISTORY = new Object();
    @Inject private AccountBean account;
    @Inject private ImportService service;
    @Inject private ImportHistoryService history;
    private transient Part file;

    public Part getFile() { return file; }
    public void setFile(Part file) { this.file = file; }
    @SuppressWarnings("unchecked")
    public List<ImportOperation> getHistory() {
        if (!account.isLoggedIn()) return List.of();
        // JSF evaluates the table value several times while rendering one response.
        return (List<ImportOperation>) FacesContext.getCurrentInstance().getAttributes()
                .computeIfAbsent(HISTORY, key -> loadHistory());
    }

    private List<ImportOperation> loadHistory() {
        try {
            return history.history(account.getUser());
        } catch (RuntimeException e) {
            System.getLogger(ImportBean.class.getName()).log(System.Logger.Level.DEBUG, "Import history unavailable", e);
            return List.of();
        }
    }

    public void upload() {
        try {
            if (file == null) throw new IllegalArgumentException("Выберите JSON-файл");
            String demo = FacesContext.getCurrentInstance().getExternalContext()
                    .getRequestHeaderMap().get("X-Lab-Import-Failure");
            try (var input = file.getInputStream()) {
                long id = service.upload(input, file.getSubmittedFileName(), account.getUser(), demo);
                message(FacesMessage.SEVERITY_INFO, "Импорт принят, ID " + id);
            }
        } catch (IOException e) {
            message(FacesMessage.SEVERITY_ERROR, "Не удалось прочитать файл");
        } catch (RuntimeException e) {
            message(FacesMessage.SEVERITY_ERROR, e.getMessage());
        } finally {
            file = null;
            FacesContext.getCurrentInstance().getAttributes().remove(HISTORY);
        }
    }

    private void message(FacesMessage.Severity severity, String text) {
        FacesContext.getCurrentInstance().addMessage(null, new FacesMessage(severity, text, null));
    }
}
