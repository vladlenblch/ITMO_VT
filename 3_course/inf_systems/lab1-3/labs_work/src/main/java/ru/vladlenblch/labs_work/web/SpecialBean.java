package ru.vladlenblch.labs_work.web;

import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.FacesContext;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import ru.vladlenblch.labs_work.model.FormOfEducation;
import ru.vladlenblch.labs_work.model.StudyGroup;
import ru.vladlenblch.labs_work.service.GroupService;
import ru.vladlenblch.labs_work.service.ConcurrentChanges;

import java.io.Serializable;
import java.util.List;

@Named("special")
@ViewScoped
public class SpecialBean implements Serializable {
    private static final long serialVersionUID = 1L;
    @Inject private GroupService service;
    @Inject private GroupBean groupsBean;
    private Integer groupId;
    private FormOfEducation form;

    public Integer getGroupId() { return groupId; }
    public void setGroupId(Integer groupId) { this.groupId = groupId; }
    public FormOfEducation getForm() { return form; }
    public void setForm(FormOfEducation form) { this.form = form; }
    public List<StudyGroup> getGroups() { return service.all(); }
    public FormOfEducation[] getForms() { return FormOfEducation.values(); }
    public StudyGroup getMinimum() { return service.minShouldBeExpelled(); }
    public StudyGroup getNewest() { return service.maxCreationDate(); }
    public List<CountRow> getCounts() {
        return service.countByShouldBeExpelled().entrySet().stream()
                .map(e -> new CountRow(e.getKey(), e.getValue())).toList();
    }

    public void addStudent() {
        try {
            if (groupId == null) throw new IllegalArgumentException("Выберите группу");
            service.addStudent(groupId);
            groupsBean.refresh();
            info("Студент добавлен");
        } catch (RuntimeException e) { error(e); }
    }

    public void changeEducation() {
        try {
            if (groupId == null) throw new IllegalArgumentException("Выберите группу");
            service.changeEducation(groupId, form);
            groupsBean.refresh();
            info("Форма обучения изменена");
        } catch (RuntimeException e) { error(e); }
    }

    private void info(String message) {
        FacesContext.getCurrentInstance().addMessage(null,
                new FacesMessage(FacesMessage.SEVERITY_INFO, message, null));
    }

    private void error(RuntimeException e) {
        FacesContext.getCurrentInstance().addMessage(null,
                new FacesMessage(FacesMessage.SEVERITY_ERROR, ConcurrentChanges.message(e), null));
    }

    public static class CountRow implements Serializable {
        private final Long value;
        private final Long count;
        public CountRow(Long value, Long count) { this.value = value; this.count = count; }
        public Long getValue() { return value; }
        public Long getCount() { return count; }
    }
}
