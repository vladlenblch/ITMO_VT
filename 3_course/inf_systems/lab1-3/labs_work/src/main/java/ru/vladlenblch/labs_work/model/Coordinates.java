package ru.vladlenblch.labs_work.model;

import jakarta.persistence.*;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.io.Serializable;

@Entity
@Cacheable
@Table(name = "coordinates")
public class Coordinates implements Serializable {
    private static final long serialVersionUID = 1L;

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Positive
    private Long id;

    @Column(name = "x")
    @DecimalMin(value = "-434", inclusive = false, message = "X должен быть больше -434")
    private float x;

    @Column(name = "y", nullable = false)
    @NotNull(message = "Укажите Y координат")
    @Min(value = -989, message = "Y координат должен быть больше -990")
    private Integer y;

    
    public Long getId() { return id; }

    public float getX() { return x; }
    public void setX(float x) { this.x = x; }

    public Integer getY() { return y; }
    public void setY(Integer y) { this.y = y; }

    @Override public String toString() { return "#" + id + " (" + x + ", " + y + ")"; }
}
