package javax.security.sasl;

import java.io.IOException;

/** Copia de la del JDK, que Android no trae (ver {@link SaslClient}). */
public class SaslException extends IOException {
    public SaslException() {
        super();
    }

    public SaslException(String detail) {
        super(detail);
    }

    public SaslException(String detail, Throwable ex) {
        super(detail, ex);
    }
}
