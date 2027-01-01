package lk.saralanka.desktop.data;

/** Answers the requests of the screens: {@link LocalApi} on the main computer, the main computer itself on the second one. */
public interface BillingApi extends AutoCloseable {

    ApiResponse handle(ApiRequest request);

    /** Reads a file of the backend, for example a customer's picture. */
    ApiResponse file(String path);

    /** Number of lines in SQLite. */
    long localCount();

    /** Number of lines and changes that the hosted database does not have yet. */
    long unsentCount();

    @Override
    void close();
}
