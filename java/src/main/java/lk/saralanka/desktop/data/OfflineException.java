package lk.saralanka.desktop.data;

/** The server did not answer. */
public class OfflineException extends ApiException {

    private static final long serialVersionUID = 1L;

    private final boolean neverSent;

    /** @param neverSent true when the request certainly did not reach the server */
    public OfflineException(boolean neverSent) {
        super(503, "No connection to the server. Please check the internet connection.");
        this.neverSent = neverSent;
    }

    public boolean isNeverSent() {
        return neverSent;
    }
}
