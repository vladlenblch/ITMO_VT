package ru.vladlenblch.labs_work.service;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.json.*;
import ru.vladlenblch.labs_work.model.*;
import ru.vladlenblch.labs_work.repository.ImportRowsRepository;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;

@ApplicationScoped
public class ImportWriter {
    @Inject private ImportRowsRepository repository;

    public void write(Connection connection, JsonArray rows, long operationId) throws SQLException {
        repository.lockUniqueness(connection);
        for (int i = 0; i < rows.size(); i++) {
            try {
                if (!(rows.get(i) instanceof JsonObject row))
                    throw new IllegalArgumentException("Ожидается объект группы");
                StudyGroup group = parse(row);
                Coordinates coordinates = group.getCoordinates();
                Person admin = group.getGroupAdmin();
                GroupService.validateGroup(group);
                GroupService.validateCoordinates(coordinates);
                if (admin != null) {
                    GroupService.validateLocation(admin.getLocation());
                    GroupService.validatePerson(admin);
                }
                repository.insert(connection, group);
            } catch (SQLException | RuntimeException e) {
                throw new IllegalArgumentException("Запись " + (i + 1) + ": " + e.getMessage(), e);
            }
        }
        repository.recordCount(connection, operationId, rows.size());
    }

    private StudyGroup parse(JsonObject row) {
        StudyGroup group = new StudyGroup();
        group.setName(text(row, "name", true));
        group.setStudentsCount(integer(row, "studentsCount"));
        group.setExpelledStudents(integer(row, "expelledStudents"));
        group.setTransferredStudents(longNumber(row, "transferredStudents"));
        group.setShouldBeExpelled(longNumber(row, "shouldBeExpelled"));
        group.setAverageMark(number(row, "averageMark").bigDecimalValue().floatValue());
        group.setFormOfEducation(enumeration(row, "formOfEducation", FormOfEducation.class, true));
        group.setSemesterEnum(enumeration(row, "semesterEnum", Semester.class, false));

        JsonObject c = object(row, "coordinates");
        Coordinates coordinates = new Coordinates();
        coordinates.setX(number(c, "coordinates.x").bigDecimalValue().floatValue());
        coordinates.setY(integer(c, "coordinates.y"));
        group.setCoordinates(coordinates);

        if (row.containsKey("groupAdmin") && !row.isNull("groupAdmin")) {
            JsonObject p = object(row, "groupAdmin");
            Person person = new Person();
            person.setName(text(p, "groupAdmin.name", true));
            person.setPassportID(text(p, "groupAdmin.passportID", true));
            person.setEyeColor(enumeration(p, "groupAdmin.eyeColor", Color.class, true));
            person.setHairColor(enumeration(p, "groupAdmin.hairColor", Color.class, true));
            person.setNationality(enumeration(p, "groupAdmin.nationality", Country.class, true));
            String birthday = text(p, "groupAdmin.birthday", false);
            if (birthday != null) {
                try { person.setBirthday(java.sql.Date.valueOf(LocalDate.parse(birthday))); }
                catch (DateTimeParseException e) {
                    throw new IllegalArgumentException("Дата рождения должна быть в формате ГГГГ-ММ-ДД", e);
                }
            }
            JsonObject l = object(p, "groupAdmin.location");
            Location location = new Location();
            location.setX(longNumber(l, "groupAdmin.location.x"));
            location.setY(integer(l, "groupAdmin.location.y"));
            location.setZ(longNumber(l, "groupAdmin.location.z"));
            location.setName(text(l, "groupAdmin.location.name", false));
            person.setLocation(location);
            group.setGroupAdmin(person);
        }
        return group;
    }

    private JsonObject object(JsonObject row, String field) {
        if (value(row, field) instanceof JsonObject value) return value;
        throw new IllegalArgumentException("Поле " + field + " должно содержать объект");
    }

    private String text(JsonObject row, String field, boolean required) {
        JsonValue value = value(row, field);
        if (!required && (value == null || value == JsonValue.NULL)) return null;
        if (value instanceof JsonString text) return text.getString();
        throw new IllegalArgumentException("Поле " + field + " должно содержать строку");
    }

    private JsonNumber number(JsonObject row, String field) {
        if (value(row, field) instanceof JsonNumber value) return value;
        throw new IllegalArgumentException("Поле " + field + " должно содержать число");
    }

    private int integer(JsonObject row, String field) {
        try { return number(row, field).intValueExact(); }
        catch (ArithmeticException e) { throw new IllegalArgumentException("Поле " + field + " должно быть целым числом в диапазоне int", e); }
    }

    private JsonValue value(JsonObject row, String field) {
        return row.get(field.substring(field.lastIndexOf('.') + 1));
    }

    private long longNumber(JsonObject row, String field) {
        try { return number(row, field).longValueExact(); }
        catch (ArithmeticException e) { throw new IllegalArgumentException("Поле " + field + " должно быть целым числом в диапазоне long", e); }
    }

    private <E extends Enum<E>> E enumeration(JsonObject row, String field, Class<E> type, boolean required) {
        String value = text(row, field, required);
        if (value == null) return null;
        try { return Enum.valueOf(type, value); }
        catch (IllegalArgumentException e) { throw new IllegalArgumentException("Недопустимое значение поля " + field + ": " + value, e); }
    }
}
