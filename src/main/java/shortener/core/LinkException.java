package shortener.core;

/** A user-facing domain error. */
public class LinkException extends RuntimeException {
    private static final long serialVersionUID = 1L;
    public LinkException(String message) { super(message); }
}
