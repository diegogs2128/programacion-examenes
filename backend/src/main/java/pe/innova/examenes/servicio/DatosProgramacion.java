package pe.innova.examenes.servicio;

public record DatosProgramacion(
        String sedeId,
        String gradoId,
        String cursoId,
        String fecha,
        String horaInicio,
        Integer duracionMinutos) {
}
