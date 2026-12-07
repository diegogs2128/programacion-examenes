package pe.innova.examenes.servicio;

public record DatosEdicion(
        String fecha,
        String horaInicio,
        Integer duracionMinutos,
        String sedeId,
        String gradoId,
        String cursoId) {

    public static DatosEdicion de(String fecha, String horaInicio, Integer duracionMinutos) {
        return new DatosEdicion(fecha, horaInicio, duracionMinutos, null, null, null);
    }
}
