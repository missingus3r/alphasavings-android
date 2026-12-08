package javax.security.sasl;

/**
 * Copia de la interfaz del JDK (módulo java.security.sasl), que Android no
 * trae. El driver de Mongo la usa para el login SCRAM: sin ella, la clase
 * del autenticador no carga y la conexión queda colgada en "Conectando".
 * En la JVM (tests) gana la del JDK.
 */
public interface SaslClient {
    String getMechanismName();

    boolean hasInitialResponse();

    byte[] evaluateChallenge(byte[] challenge) throws SaslException;

    boolean isComplete();

    byte[] unwrap(byte[] incoming, int offset, int len) throws SaslException;

    byte[] wrap(byte[] outgoing, int offset, int len) throws SaslException;

    Object getNegotiatedProperty(String propName);

    void dispose() throws SaslException;
}
