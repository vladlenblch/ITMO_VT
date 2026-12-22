package ru.vladlenblch.labs_work.model;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.io.Serializable;
import java.util.Date;

@Entity
@Table(name = "persons")
public class Person implements Serializable {
    private static final long serialVersionUID = 1L;

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Positive
    private Long id;

    @Column(name = "name", nullable = false)
    @NotNull(message = "Укажите имя администратора")
    @NotBlank(message = "Имя администратора не может быть пустым")
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "eye_color", nullable = false)
    @NotNull(message = "Выберите цвет глаз")
    private Color eyeColor;

    @Enumerated(EnumType.STRING)
    @Column(name = "hair_color", nullable = false)
    @NotNull(message = "Выберите цвет волос")
    private Color hairColor;

    @ManyToOne(optional = false)
    @JoinColumn(name = "location_id", nullable = false)
    @NotNull(message = "Выберите местоположение")
    private Location location;

    @Temporal(TemporalType.DATE)
    @Column(name = "birthday", nullable = true)
    private Date birthday;

    @Column(name = "passport_id", nullable = false)
    @NotNull(message = "Укажите паспорт")
    @NotBlank(message = "Укажите паспорт")
    @Size(min = 6, message = "Паспорт должен содержать минимум 6 символов")
    private String passportID;

    @Enumerated(EnumType.STRING)
    @Column(name = "nationality", nullable = false)
    @NotNull(message = "Выберите гражданство")
    private Country nationality;


    public Long getId() { return id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public Color getEyeColor() { return eyeColor; }
    public void setEyeColor(Color eyeColor) { this.eyeColor = eyeColor; }

    public Color getHairColor() { return hairColor; }
    public void setHairColor(Color hairColor) { this.hairColor = hairColor; }

    public Location getLocation() { return location; }
    public void setLocation(Location location) { this.location = location; }

    public Date getBirthday() { return birthday; }
    public void setBirthday(Date birthday) { this.birthday = birthday; }

    public String getPassportID() { return passportID; }
    public void setPassportID(String passportID) { this.passportID = passportID; }

    public Country getNationality() { return nationality; }
    public void setNationality(Country nationality) { this.nationality = nationality; }
    
    @Override public String toString() { return "#" + id + " " + name; }
}
