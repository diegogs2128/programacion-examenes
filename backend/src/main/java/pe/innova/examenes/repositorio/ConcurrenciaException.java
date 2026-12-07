package pe.innova.examenes.repositorio;

public class ConcurrenciaException extends RuntimeException {

    public ConcurrenciaException(String mensaje, Throwable causa) {
        super(mensaje, causa);
    }
}
