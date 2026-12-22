package ru.vladlenblch.labs_work.model;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.io.Serializable;
import java.util.Date;

@Entity
@Table(name = "study_groups")
public class StudyGroup implements Serializable {
    private static final long serialVersionUID = 1L;

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    @Positive(message = "ID группы должен быть больше 0")
    private Integer id;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "name", nullable = false)
    @NotNull(message = "Укажите название группы")
    @NotBlank(message = "Название группы не может быть пустым")
    private String name;

    @ManyToOne(optional = false)
    @JoinColumn(name = "coordinates_id", nullable = false)
    @NotNull(message = "Выберите координаты")
    private Coordinates coordinates;

    @Temporal(TemporalType.TIMESTAMP)
    @Column(name = "creation_date", nullable = false, updatable = false)
    @NotNull(message = "Дата создания группы не задана")
    private Date creationDate;

    @Column(name = "students_count", nullable = false)
    @NotNull(message = "Укажите количество студентов")
    @Positive(message = "Количество студентов должно быть больше 0")
    private Integer studentsCount;

    @Column(name = "expelled_students")
    @Positive(message = "Количество отчисленных должно быть больше 0")
    private int expelledStudents;

    @Column(name = "transferred_students", nullable = false)
    @NotNull(message = "Укажите количество переведённых")
    @Positive(message = "Количество переведённых должно быть больше 0")
    private Long transferredStudents;

    @Enumerated(EnumType.STRING)
    @Column(name = "form_of_education", nullable = false)
    @NotNull(message = "Выберите форму обучения")
    private FormOfEducation formOfEducation;

    @Column(name = "should_be_expelled")
    @Positive(message = "Количество к отчислению должно быть больше 0")
    private long shouldBeExpelled;

    @Column(name = "average_mark")
    @Positive(message = "Средний балл должен быть больше 0")
    private float averageMark;

    @Enumerated(EnumType.STRING)
    @Column(name = "semester", nullable = true)
    private Semester semesterEnum;

    @ManyToOne
    @JoinColumn(name = "group_admin_id")
    private Person groupAdmin;


    @PrePersist
    void beforeInsert() { creationDate = new Date(); }

    public Integer getId() { return id; }
    public long getVersion() { return version; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public Coordinates getCoordinates() { return coordinates; }
    public void setCoordinates(Coordinates coordinates) { this.coordinates = coordinates; }

    public Date getCreationDate() { return creationDate; }

    public Integer getStudentsCount() { return studentsCount; }
    public void setStudentsCount(Integer studentsCount) { this.studentsCount = studentsCount; }

    public int getExpelledStudents() { return expelledStudents; }
    public void setExpelledStudents(int expelledStudents) { this.expelledStudents = expelledStudents; }

    public Long getTransferredStudents() { return transferredStudents; }
    public void setTransferredStudents(Long transferredStudents) { this.transferredStudents = transferredStudents; }

    public FormOfEducation getFormOfEducation() { return formOfEducation; }
    public void setFormOfEducation(FormOfEducation formOfEducation) { this.formOfEducation = formOfEducation; }

    public long getShouldBeExpelled() { return shouldBeExpelled; }
    public void setShouldBeExpelled(long shouldBeExpelled) { this.shouldBeExpelled = shouldBeExpelled; }

    public float getAverageMark() { return averageMark; }
    public void setAverageMark(float averageMark) { this.averageMark = averageMark; }

    public Semester getSemesterEnum() { return semesterEnum; }
    public void setSemesterEnum(Semester semesterEnum) { this.semesterEnum = semesterEnum; }

    public Person getGroupAdmin() { return groupAdmin; }
    public void setGroupAdmin(Person groupAdmin) { this.groupAdmin = groupAdmin; }
    
    public String getAdminName() { return groupAdmin == null ? null : groupAdmin.getName(); }
    public String getFormName() { return formOfEducation == null ? null : formOfEducation.name(); }
    public String getSemesterName() { return semesterEnum == null ? null : semesterEnum.name(); }
}
