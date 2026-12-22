package ru.vladlenblch.labs_work.web;

import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.FacesContext;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import ru.vladlenblch.labs_work.model.*;
import ru.vladlenblch.labs_work.service.GroupService;

import java.io.Serializable;
import java.util.List;

@Named("catalog")
@ViewScoped
public class CatalogBean implements Serializable {
    private static final long serialVersionUID = 1L;
    @Inject private GroupService service;
    private Coordinates coordinates = new Coordinates();
    private Location location = new Location();
    private Person person = new Person();
    private Float coordinatesX;
    private Long locationX;
    private Integer locationY;
    private Long locationZ;
    private Long locationId;

    public Coordinates getCoordinates() { return coordinates; }
    public Location getLocation() { return location; }
    public Person getPerson() { return person; }
    public Float getCoordinatesX() { return coordinatesX; }
    public void setCoordinatesX(Float coordinatesX) { this.coordinatesX = coordinatesX; }
    public Long getLocationX() { return locationX; }
    public void setLocationX(Long locationX) { this.locationX = locationX; }
    public Integer getLocationY() { return locationY; }
    public void setLocationY(Integer locationY) { this.locationY = locationY; }
    public Long getLocationZ() { return locationZ; }
    public void setLocationZ(Long locationZ) { this.locationZ = locationZ; }
    public Long getLocationId() { return locationId; }
    public void setLocationId(Long locationId) { this.locationId = locationId; }
    public List<Coordinates> getAllCoordinates() { return service.coordinates(); }
    public List<Location> getAllLocations() { return service.locations(); }
    public List<Person> getAllPersons() { return service.persons(); }
    public Color[] getColors() { return Color.values(); }
    public Country[] getCountries() { return Country.values(); }

    public void saveCoordinates() {
        try {
            if (coordinatesX == null) throw new IllegalArgumentException("Укажите X координат");
            coordinates.setX(coordinatesX);
            service.addCoordinates(coordinates);
            coordinates = new Coordinates();
            coordinatesX = null;
            info("Координаты созданы");
        } catch (RuntimeException e) { error(e); }
    }

    public void saveLocation() {
        try {
            if (locationX == null || locationY == null || locationZ == null)
                throw new IllegalArgumentException("Укажите X, Y и Z местоположения");
            location.setX(locationX);
            location.setY(locationY);
            location.setZ(locationZ);
            service.addLocation(location);
            location = new Location();
            locationX = null;
            locationY = null;
            locationZ = null;
            info("Местоположение создано");
        } catch (RuntimeException e) { error(e); }
    }

    public void savePerson() {
        try {
            service.addPerson(person, locationId);
            person = new Person();
            locationId = null;
            info("Администратор создан");
        } catch (RuntimeException e) { error(e); }
    }

    private void info(String message) {
        FacesContext.getCurrentInstance().addMessage(null,
                new FacesMessage(FacesMessage.SEVERITY_INFO, message, null));
    }

    private void error(RuntimeException e) {
        FacesContext.getCurrentInstance().addMessage(null,
                new FacesMessage(FacesMessage.SEVERITY_ERROR, e.getMessage(), null));
    }
}
