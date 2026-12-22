package ru.vladlenblch.labs_work.model;

import jakarta.persistence.*;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import java.io.Serializable;

@Entity
@Cacheable
@Table(name = "locations")
public class Location implements Serializable {
    private static final long serialVersionUID = 1L;

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Positive
    private Long id;

    @Column(name = "x")
    private long x;

    @Column(name = "y")
    private int y;

    @Column(name = "z")
    private long z;

    @Column(name = "name", nullable = true)
    @Pattern(regexp = "(?s).*\\S.*", message = "Название местоположения не может быть пустым")
    private String name;


    public Long getId() { return id; }

    public long getX() { return x; }
    public void setX(long x) { this.x = x; }

    public int getY() { return y; }
    public void setY(int y) { this.y = y; }

    public long getZ() { return z; }
    public void setZ(long z) { this.z = z; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    
    @Override public String toString() { return "#" + id + " (" + x + ", " + y + ", " + z + ")"; }
}
