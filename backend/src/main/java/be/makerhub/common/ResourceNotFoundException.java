package be.makerhub.common;

/**
 * Levée quand une ressource demandée n'existe pas ; traduite en 404 par le GlobalExceptionHandler.
 */
public class ResourceNotFoundException extends RuntimeException {

    public ResourceNotFoundException(String message) {
        super(message);
    }
}
