package net.kebabrepublic.passport.service;

/** A business rule failure with a messages.yml key, shown to the command sender. */
public final class PassportException extends RuntimeException {

    private final String key;
    private final transient Object[] args;

    public PassportException(String key, Object... args) {
        super(key, null, false, false);
        this.key = key;
        this.args = args;
    }

    public String key() {
        return key;
    }

    public Object[] args() {
        return args;
    }

    /** Unwraps CompletionException layers. */
    public static Throwable unwrap(Throwable t) {
        Throwable cur = t;
        while ((cur instanceof java.util.concurrent.CompletionException
                || cur instanceof java.util.concurrent.ExecutionException) && cur.getCause() != null) {
            cur = cur.getCause();
        }
        return cur;
    }
}
