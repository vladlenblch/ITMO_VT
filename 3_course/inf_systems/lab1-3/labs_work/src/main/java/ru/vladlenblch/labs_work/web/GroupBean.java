package ru.vladlenblch.labs_work.web;

import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.FacesContext;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import ru.vladlenblch.labs_work.model.*;
import ru.vladlenblch.labs_work.service.GroupService;
import ru.vladlenblch.labs_work.service.ConcurrentChanges;

import java.io.Serializable;
import java.util.List;

@Named("groups")
@ViewScoped
public class GroupBean implements Serializable {
    private static final long serialVersionUID = 1L;
    @Inject private GroupService service;

    private Integer lookupId;
    private List<StudyGroup> all;
    private StudyGroup group = new StudyGroup();
    private Long coordinatesId;
    private Long adminId;
    private Integer expelledStudentsInput;
    private Long shouldBeExpelledInput;
    private Float averageMarkInput;
    private boolean editing;
    private Integer selectedId;
    private StudyGroup selectedGroup;
    private Long deleteVersion;

    public Integer getLookupId() { return lookupId; }
    public void setLookupId(Integer lookupId) { this.lookupId = lookupId; }
    public StudyGroup getGroup() { return group; }
    public Long getCoordinatesId() { return coordinatesId; }
    public void setCoordinatesId(Long coordinatesId) { this.coordinatesId = coordinatesId; }
    public Long getAdminId() { return adminId; }
    public void setAdminId(Long adminId) { this.adminId = adminId; }
    public Integer getExpelledStudentsInput() { return expelledStudentsInput; }
    public void setExpelledStudentsInput(Integer expelledStudentsInput) { this.expelledStudentsInput = expelledStudentsInput; }
    public Long getShouldBeExpelledInput() { return shouldBeExpelledInput; }
    public void setShouldBeExpelledInput(Long shouldBeExpelledInput) { this.shouldBeExpelledInput = shouldBeExpelledInput; }
    public Float getAverageMarkInput() { return averageMarkInput; }
    public void setAverageMarkInput(Float averageMarkInput) { this.averageMarkInput = averageMarkInput; }
    public boolean isEditing() { return editing; }
    public StudyGroup getSelectedGroup() { return selectedGroup; }
    public List<StudyGroup> getAll() {
        if (all == null) all = service.all();
        return all;
    }
    public int getTotal() { return getAll().size(); }
    public List<Coordinates> getCoordinates() { return service.coordinates(); }
    public List<Person> getPersons() { return service.persons(); }
    public FormOfEducation[] getEducationForms() { return FormOfEducation.values(); }
    public Semester[] getSemesters() { return Semester.values(); }

    public void prepareCreate() {
        group = new StudyGroup();
        coordinatesId = null;
        adminId = null;
        expelledStudentsInput = null;
        shouldBeExpelledInput = null;
        averageMarkInput = null;
        editing = false;
    }

    public void prepareEdit(Integer id) {
        StudyGroup found = service.find(id);
        if (found == null) { fail("Группа не найдена"); return; }
        group = found;
        coordinatesId = found.getCoordinates().getId();
        adminId = found.getGroupAdmin() == null ? null : found.getGroupAdmin().getId();
        expelledStudentsInput = found.getExpelledStudents();
        shouldBeExpelledInput = found.getShouldBeExpelled();
        averageMarkInput = found.getAverageMark();
        editing = true;
    }

    public void prepareView(Integer id) {
        selectedId = id;
        refreshSelected();
    }

    public void prepareDelete(Integer id) {
        selectedId = id;
        refreshSelected();
        deleteVersion = selectedGroup == null ? null : selectedGroup.getVersion();
    }

    public void openById() {
        if (lookupId == null || lookupId <= 0) { fail("ID должен быть больше 0"); return; }
        prepareView(lookupId);
        if (selectedGroup == null) fail("Группа с ID " + lookupId + " не найдена");
    }

    public void refresh() {
        all = service.all();
        refreshSelected();
    }

    public void refreshSelected() {
        if (selectedId != null) selectedGroup = service.find(selectedId);
    }

    public void saveInline() {
        try {
            if (expelledStudentsInput == null) throw new IllegalArgumentException("Укажите количество отчисленных");
            if (shouldBeExpelledInput == null) throw new IllegalArgumentException("Укажите количество к отчислению");
            if (averageMarkInput == null) throw new IllegalArgumentException("Укажите средний балл");
            group.setExpelledStudents(expelledStudentsInput);
            group.setShouldBeExpelled(shouldBeExpelledInput);
            group.setAverageMark(averageMarkInput);
            Integer savedId = service.save(group, coordinatesId, adminId);
            all = service.all();
            selectedId = savedId;
            selectedGroup = service.find(savedId);
            info(editing ? "Группа изменена" : "Группа создана");
        } catch (RuntimeException e) { fail(ConcurrentChanges.message(e)); }
    }

    public void deleteInline() {
        try {
            if (selectedId == null) throw new IllegalArgumentException("Группа не выбрана");
            service.delete(selectedId, deleteVersion);
            all = service.all();
            selectedId = null;
            selectedGroup = null;
            info("Группа удалена");
        } catch (RuntimeException e) { fail(ConcurrentChanges.message(e)); }
    }

    private void info(String message) {
        FacesContext.getCurrentInstance().addMessage(null,
                new FacesMessage(FacesMessage.SEVERITY_INFO, message, null));
    }

    private void fail(String message) {
        FacesContext context = FacesContext.getCurrentInstance();
        context.addMessage(null, new FacesMessage(FacesMessage.SEVERITY_ERROR, message, null));
        context.validationFailed();
    }
}
