package pl.mobilemanagement.izarzadca.tabs.myservices.common.api.model;

import java.util.Date;
import java.util.List;

public class DuringOrderDetailsApiModel {
    public final String number;
    public final String name;
    public final String lastname;
    public final String emial;
    public final String email;
    public final String phone;
    public final String issueDescription;
    public final Date startDateTime;
    public final Date endDateTime;
    public final String street;
    public final String postalCode;
    public final String city;
    public final String country;
    // Keep aliases used by legacy API payloads; iOS accepts these variants too.
    public String Country;
    public double lat;
    public double lng;
    public double latitude;
    public double longitude;
    public double Lat;
    public double Lng;
    public double Latitude;
    public double Longitude;
    public final String serviceName;
    public final List<String> photos;

    public DuringOrderDetailsApiModel(String number, String name, String lastname, String emial, String phone, String issueDescription, Date startDateTime, Date endDateTime, String street, String postalCode, String city, String country, String serviceName, List<String> photos, String id) {
        this.number = number;
        this.name = name;
        this.lastname = lastname;
        this.emial = emial;
        this.email = emial;
        this.phone = phone;
        this.issueDescription = issueDescription;
        this.startDateTime = startDateTime;
        this.endDateTime = endDateTime;
        this.street = street;
        this.postalCode = postalCode;
        this.city = city;
        this.country = country;
        this.Country = country;
        this.serviceName = serviceName;
        this.photos = photos;
    }

    public String getFullName() {
        String first = name == null ? "" : name.trim();
        String last = lastname == null ? "" : lastname.trim();
        return (first + " " + last).trim();
    }

    public String getEmail() {
        return !isBlank(email) ? email : (emial == null ? "" : emial);
    }

    public String getCountry() {
        return !isBlank(country) ? country : (Country == null ? "" : Country);
    }

    public double getLatitude() {
        if (lat != 0d) return lat;
        if (latitude != 0d) return latitude;
        if (Lat != 0d) return Lat;
        return Latitude;
    }

    public double getLongitude() {
        if (lng != 0d) return lng;
        if (longitude != 0d) return longitude;
        if (Lng != 0d) return Lng;
        return Longitude;
    }

    public String getAddress() {
        String streetLine = joinNonEmpty(street, number, " ");
        String cityLine = joinNonEmpty(postalCode, city, " ");
        return joinNonEmpty(streetLine, joinNonEmpty(cityLine, getCountry(), ", "), ", ");
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static String joinNonEmpty(String first, String second, String separator) {
        String a = first == null ? "" : first.trim();
        String b = second == null ? "" : second.trim();
        if (a.isEmpty()) return b;
        if (b.isEmpty()) return a;
        return a + separator + b;
    }
}
