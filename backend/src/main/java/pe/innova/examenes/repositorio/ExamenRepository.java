package pe.innova.examenes.repositorio;

import pe.innova.examenes.modelo.Agenda;
import pe.innova.examenes.modelo.Examen;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface ExamenRepository {

    Optional<Examen> buscarPorId(String id);

    List<Examen> listarPorSedeYFecha(String sedeId, LocalDate fecha);

    Agenda obtenerAgenda(String sedeId, String gradoId, LocalDate fecha);

    void guardar(Examen examen, List<Agenda> agendas);
}
