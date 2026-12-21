package pl.mobilemanagement.izarzadca.tabs.myservices.common.api.model;

import java.util.Date;
import java.util.List;

public class DuringOrderDetailsApiModel {
    public final String number;
    public final String name;
    public final String lastname;
    public final String email;
    public final String phone;
    public final String issueDescription;
    public final Date startDateTime;
    public final Date endDateTime;
    public final String street;
    public final String postalCode;
    public final String city;
    public final String country;
    public double lat;
    public double lng;
    public final String serviceName;
    public final List<String> photos;

    public DuringOrderDetailsApiModel(String number, String name, String lastname, String emial, String phone, String issueDescription, Date startDateTime, Date endDateTime, String street, String postalCode, String city, String country, String serviceName, List<String> photos, String id) {
        this.number = number;
        this.name = name;
        this.lastname = lastname;
        this.email = emial;
        this.phone = phone;
        this.issueDescription = issueDescription;
        this.startDateTime = startDateTime;
        this.endDateTime = endDateTime;
        this.street = street;
        this.postalCode = postalCode;
        this.city = city;
        this.country = country;
        this.serviceName = serviceName;
        this.photos = photos;
    }

    public String getFullName() {
        String first = name == null ? "" : name.trim();
        String last = lastname == null ? "" : lastname.trim();
        return (first + " " + last).trim();
    }

    public String getAddress() {
        String streetLine = joinNonEmpty(street, number, " ");
        String cityLine = joinNonEmpty(postalCode, city, " ");
        return joinNonEmpty(streetLine, joinNonEmpty(cityLine, country, ", "), ", ");
    }

    private static String joinNonEmpty(String first, String second, String separator) {
        String a = first == null ? "" : first.trim();
        String b = second == null ? "" : second.trim();
        if (a.isEmpty()) return b;
        if (b.isEmpty()) return a;
        return a + separator + b;
    }
}
