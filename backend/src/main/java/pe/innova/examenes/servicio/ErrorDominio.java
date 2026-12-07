package pe.innova.examenes.servicio;

import java.util.List;

public class ErrorDominio extends RuntimeException {

    public enum Tipo {
        DATOS_INVALIDOS,
        NO_ENCONTRADO,
        CONFLICTO
    }

    public record ErrorCampo(String campo, String mensaje) {
    }

    private final Tipo tipo;
    private final String codigo;
    private final List<ErrorCampo> errores;

    private ErrorDominio(Tipo tipo, String codigo, String mensaje, List<ErrorCampo> errores) {
        super(mensaje);
        this.tipo = tipo;
        this.codigo = codigo;
        this.errores = List.copyOf(errores);
    }

    public static ErrorDominio datosInvalidos(List<ErrorCampo> errores) {
        return new ErrorDominio(Tipo.DATOS_INVALIDOS, "DATOS_INVALIDOS", "Los datos enviados no son válidos.", errores);
    }

    public static ErrorDominio datoInvalido(String codigo, String campo, String mensaje) {
        return new ErrorDominio(Tipo.DATOS_INVALIDOS, codigo, mensaje, List.of(new ErrorCampo(campo, mensaje)));
    }

    public static ErrorDominio solicitudInvalida(String codigo, String mensaje) {
        return new ErrorDominio(Tipo.DATOS_INVALIDOS, codigo, mensaje, List.of());
    }

    public static ErrorDominio noEncontrado(String codigo, String mensaje) {
        return new ErrorDominio(Tipo.NO_ENCONTRADO, codigo, mensaje, List.of());
    }

    public static ErrorDominio conflicto(String codigo, String mensaje) {
        return new ErrorDominio(Tipo.CONFLICTO, codigo, mensaje, List.of());
    }

    public Tipo tipo() {
        return tipo;
    }

    public String codigo() {
        return codigo;
    }

    public List<ErrorCampo> errores() {
        return errores;
    }
}
