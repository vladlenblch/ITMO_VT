package ru.vladlenblch.labs_work.repository;

import jakarta.enterprise.context.ApplicationScoped;
import ru.vladlenblch.labs_work.model.Location;
import ru.vladlenblch.labs_work.model.Person;
import ru.vladlenblch.labs_work.model.StudyGroup;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;

@ApplicationScoped
public class ImportRowsRepository {
    public void lockUniqueness(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(GroupRepository.LOCK_UNIQUENESS)) {
            statement.execute();
        }
    }

    public void insert(Connection connection, StudyGroup group) throws SQLException {
        String name = group.getName().trim();
        if (selectId(connection, "SELECT id FROM study_groups WHERE trim(name) = ? LIMIT 1", name) != null)
            throw new IllegalArgumentException("Группа с таким названием уже существует");

        var coordinates = group.getCoordinates();
        long coordinatesId = insertId(connection, "INSERT INTO coordinates (x, y) VALUES (?, ?) RETURNING id",
                coordinates.getX(), coordinates.getY());
        var admin = group.getGroupAdmin();
        Long adminId = admin == null ? null : insertAdmin(connection, admin);
        try (var statement = statement(connection, """
                INSERT INTO study_groups
                (name, coordinates_id, students_count, expelled_students, transferred_students,
                 form_of_education, should_be_expelled, average_mark, semester, group_admin_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, name, coordinatesId, group.getStudentsCount(), group.getExpelledStudents(),
                group.getTransferredStudents(), group.getFormName(), group.getShouldBeExpelled(),
                group.getAverageMark(), group.getSemesterName(), adminId)) {
            statement.executeUpdate();
        }
    }

    public void recordCount(Connection connection, long id, int count) throws SQLException {
        try (var statement = statement(connection, """
                UPDATE import_operations SET db_count = ?
                WHERE id = ? AND status = 'PROCESSING' AND db_count IS NULL
                """, count, id)) {
            if (statement.executeUpdate() != 1) throw new IllegalStateException("Импорт уже завершён");
        }
    }

    private long insertAdmin(Connection connection, Person person) throws SQLException {
        Location location = person.getLocation();
        if (selectId(connection, "SELECT id FROM locations WHERE x = ? AND y = ? AND z = ? LIMIT 1",
                location.getX(), location.getY(), location.getZ()) != null)
            throw new IllegalArgumentException("Местоположение с такими координатами X, Y и Z уже существует");
        long locationId = insertId(connection, "INSERT INTO locations (x, y, z, name) VALUES (?, ?, ?, ?) RETURNING id",
                location.getX(), location.getY(), location.getZ(), location.getName());

        String passport = person.getPassportID().trim();
        if (selectId(connection, "SELECT id FROM persons WHERE trim(passport_id) = ? LIMIT 1", passport) != null)
            throw new IllegalArgumentException("Человек с таким номером паспорта уже существует");
        return insertId(connection, """
                INSERT INTO persons (name, eye_color, hair_color, location_id, birthday, passport_id, nationality)
                VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id
                """, person.getName().trim(), person.getEyeColor().name(), person.getHairColor().name(),
                locationId, person.getBirthday(), passport, person.getNationality().name());
    }

    private static long insertId(Connection connection, String sql, Object... values) throws SQLException {
        Long id = selectId(connection, sql, values);
        if (id == null) throw new SQLException("PostgreSQL не вернул идентификатор");
        return id;
    }

    private static Long selectId(Connection connection, String sql, Object... values) throws SQLException {
        try (var statement = statement(connection, sql, values);
             var result = statement.executeQuery()) {
            return result.next() ? result.getLong(1) : null;
        }
    }

    private static PreparedStatement statement(Connection connection, String sql, Object... values) throws SQLException {
        var result = connection.prepareStatement(sql);
        try {
            for (int i = 0; i < values.length; i++) result.setObject(i + 1, values[i]);
            return result;
        } catch (SQLException e) {
            try { result.close(); }
            catch (SQLException closeError) { e.addSuppressed(closeError); }
            throw e;
        }
    }
}
