package pe.innova.examenes.modelo;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

public record Examen(
        String id,
        String sedeId,
        String gradoId,
        String cursoId,
        LocalDate fecha,
        LocalTime horaInicio,
        int duracionMinutos,
        EstadoExamen estado,
        Instant creadoEn,
        Instant actualizadoEn) {

    public int inicioEnMinutos() {
        return horaInicio.getHour() * 60 + horaInicio.getMinute();
    }

    public int finEnMinutos() {
        return inicioEnMinutos() + duracionMinutos;
    }

    public LocalDateTime inicio() {
        return LocalDateTime.of(fecha, horaInicio);
    }

    public boolean estaCancelado() {
        return estado == EstadoExamen.CANCELADO;
    }

    public Examen conHorario(LocalDate nuevaFecha, LocalTime nuevaHora, int nuevaDuracion, Instant ahora) {
        return new Examen(id, sedeId, gradoId, cursoId, nuevaFecha, nuevaHora, nuevaDuracion, estado, creadoEn, ahora);
    }

    public Examen cancelado(Instant ahora) {
        return new Examen(id, sedeId, gradoId, cursoId, fecha, horaInicio, duracionMinutos,
                EstadoExamen.CANCELADO, creadoEn, ahora);
    }
}
