package lk.saralanka.desktop.data;

/** The login a request belongs to, and the computer it comes from. */
public class User {

    private static final String LIMITED_ROLE = "User";

    private final String id;
    private final String role;
    private final String station;
    private final String token;

    public User(String id, String role, String station, String token) {
        this.id = id;
        this.role = role;
        this.station = station;
        this.token = token;
    }

    public String getId() {
        return id;
    }

    public String getStation() {
        return station;
    }

    public String getToken() {
        return token;
    }

    /** Role "User" gets only its own records from the server, and here as well. */
    public boolean seesOnlyOwnRecords() {
        return LIMITED_ROLE.equals(role);
    }
}
