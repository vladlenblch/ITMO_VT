package ru.vladlenblch.labs_work.service;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import ru.vladlenblch.labs_work.model.*;
import ru.vladlenblch.labs_work.repository.GroupRepository;

import java.util.List;
import java.util.Map;
import java.util.Comparator;
import java.util.Objects;
import java.util.stream.Collectors;

@ApplicationScoped
@Transactional
public class GroupService {
    @Inject
    private GroupRepository repository;
    public List<StudyGroup> all() {
        return repository.all();
    }

    public StudyGroup find(Integer id) {
        if (id == null) return null;
        return repository.findGroup(id);
    }

    public List<Coordinates> coordinates() {
        return repository.coordinates();
    }

    public List<Location> locations() {
        return repository.locations();
    }

    public List<Person> persons() {
        return repository.persons();
    }

    public Integer save(StudyGroup input, Long coordinatesId, Long adminId) {
        validateGroup(input);
        String name = input.getName().trim();
        repository.lockUniqueness();
        if (repository.all().stream().anyMatch(g -> !Objects.equals(g.getId(), input.getId())
                && g.getName().trim().equals(name)))
            throw new IllegalArgumentException("Группа с таким названием уже существует");
        if (coordinatesId == null) throw new IllegalArgumentException("Выберите координаты");
        Coordinates coordinates = repository.findCoordinates(coordinatesId);
        if (coordinates == null) throw new IllegalArgumentException("Координаты не найдены");
        Person admin = adminId == null ? null : repository.findPerson(adminId);
        if (adminId != null && admin == null) throw new IllegalArgumentException("Администратор не найден");
        StudyGroup group = input.getId() == null ? new StudyGroup() : repository.findGroup(input.getId());
        if (group == null) throw new IllegalArgumentException("Группа не найдена");
        if (input.getId() != null && group.getVersion() != input.getVersion())
            throw new IllegalArgumentException("Группа изменена другим пользователем. Откройте её заново");
        group.setName(name);
        group.setCoordinates(coordinates);
        group.setStudentsCount(input.getStudentsCount());
        group.setExpelledStudents(input.getExpelledStudents());
        group.setTransferredStudents(input.getTransferredStudents());
        group.setFormOfEducation(input.getFormOfEducation());
        group.setShouldBeExpelled(input.getShouldBeExpelled());
        group.setAverageMark(input.getAverageMark());
        group.setSemesterEnum(input.getSemesterEnum());
        group.setGroupAdmin(admin);
        return repository.saveGroup(group);
    }

    public void delete(Integer id, Long expectedVersion) {
        StudyGroup group = repository.findGroup(id);
        if (group == null) throw new IllegalArgumentException("Группа не найдена");
        if (expectedVersion == null || group.getVersion() != expectedVersion)
            throw new IllegalArgumentException("Группа изменена другим пользователем. Откройте удаление заново");
        repository.remove(group);
    }

    public void addCoordinates(Coordinates value) {
        validateCoordinates(value);
        repository.persist(value);
    }

    public void addLocation(Location value) {
        validateLocation(value);
        repository.lockUniqueness();
        if (repository.locations().stream().anyMatch(l -> l.getX() == value.getX()
                && l.getY() == value.getY() && l.getZ() == value.getZ()))
            throw new IllegalArgumentException("Местоположение с такими координатами X, Y и Z уже существует");
        repository.persist(value);
    }

    public void addPerson(Person value, Long locationId) {
        validatePerson(value);
        String passportID = value.getPassportID().trim();
        repository.lockUniqueness();
        if (repository.persons().stream().anyMatch(p -> p.getPassportID().trim().equals(passportID)))
            throw new IllegalArgumentException("Человек с таким номером паспорта уже существует");
        if (locationId == null) throw new IllegalArgumentException("Выберите местоположение");
        Location location = repository.findLocation(locationId);
        if (location == null) throw new IllegalArgumentException("Местоположение не найдено");
        value.setName(value.getName().trim());
        value.setPassportID(passportID);
        value.setLocation(location);
        repository.persist(value);
    }

    public StudyGroup minShouldBeExpelled() {
        return all().stream().min(Comparator.comparingLong(StudyGroup::getShouldBeExpelled)).orElse(null);
    }

    public StudyGroup maxCreationDate() {
        return all().stream().max(Comparator.comparing(StudyGroup::getCreationDate)).orElse(null);
    }

    public Map<Long, Long> countByShouldBeExpelled() {
        return all().stream().collect(Collectors.groupingBy(StudyGroup::getShouldBeExpelled,
                java.util.TreeMap::new, Collectors.counting()));
    }

    public void addStudent(Integer id) {
        StudyGroup group = repository.findGroup(id);
        if (group == null) throw new IllegalArgumentException("Группа не найдена");
        if (group.getStudentsCount() == Integer.MAX_VALUE) throw new IllegalArgumentException("Достигнуто максимальное количество студентов");
        group.setStudentsCount(group.getStudentsCount() + 1);
    }

    public void changeEducation(Integer id, FormOfEducation form) {
        if (form == null) throw new IllegalArgumentException("Выберите форму обучения");
        StudyGroup group = repository.findGroup(id);
        if (group == null) throw new IllegalArgumentException("Группа не найдена");
        group.setFormOfEducation(form);
    }

    static void validateCoordinates(Coordinates value) {
        if (!Float.isFinite(value.getX()) || value.getX() <= -434) throw new IllegalArgumentException("X должен быть больше -434");
        if (value.getY() == null || value.getY() <= -990) throw new IllegalArgumentException("Y должен быть больше -990");
    }

    static void validateLocation(Location value) {
        if (value.getName() != null && value.getName().isBlank())
            throw new IllegalArgumentException("Название местоположения не может быть пустым");
    }

    static void validatePerson(Person value) {
        if (value.getName() == null || value.getName().isBlank()) throw new IllegalArgumentException("Имя администратора обязательно");
        if (value.getEyeColor() == null || value.getHairColor() == null) throw new IllegalArgumentException("Укажите цвет глаз и волос");
        if (value.getNationality() == null) throw new IllegalArgumentException("Укажите гражданство");
        if (value.getPassportID() == null || value.getPassportID().isBlank() || value.getPassportID().trim().length() < 6)
            throw new IllegalArgumentException("Номер паспорта должен содержать минимум 6 символов");
    }

    static void validateGroup(StudyGroup value) {
        if (value.getName() == null || value.getName().isBlank()) throw new IllegalArgumentException("Название группы обязательно");
        if (value.getStudentsCount() == null || value.getStudentsCount() <= 0) throw new IllegalArgumentException("Количество студентов должно быть больше 0");
        if (value.getExpelledStudents() <= 0) throw new IllegalArgumentException("Количество отчисленных должно быть больше 0");
        if (value.getTransferredStudents() == null || value.getTransferredStudents() <= 0) throw new IllegalArgumentException("Количество переведённых должно быть больше 0");
        if (value.getFormOfEducation() == null) throw new IllegalArgumentException("Выберите форму обучения");
        if (value.getShouldBeExpelled() <= 0) throw new IllegalArgumentException("Поле shouldBeExpelled должно быть больше 0");
        if (!Float.isFinite(value.getAverageMark()) || value.getAverageMark() <= 0) throw new IllegalArgumentException("Средний балл должен быть больше 0");
    }
}
