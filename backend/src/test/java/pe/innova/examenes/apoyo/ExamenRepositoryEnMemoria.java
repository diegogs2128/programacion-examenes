package pe.innova.examenes.apoyo;

import pe.innova.examenes.modelo.Agenda;
import pe.innova.examenes.modelo.Examen;
import pe.innova.examenes.repositorio.ConcurrenciaException;
import pe.innova.examenes.repositorio.ExamenRepository;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class ExamenRepositoryEnMemoria implements ExamenRepository {

    private final Map<String, Examen> examenes = new LinkedHashMap<>();
    private final Map<String, Agenda> agendas = new HashMap<>();
    private int conflictosSimulados;
    private Runnable antesDeGuardar;
    private int escrituras;

    @Override
    public Optional<Examen> buscarPorId(String id) {
        return Optional.ofNullable(examenes.get(id));
    }

    @Override
    public List<Examen> listarPorSedeYFecha(String sedeId, LocalDate fecha) {
        return examenes.values().stream()
                .filter(e -> e.sedeId().equals(sedeId) && e.fecha().equals(fecha))
                .sorted(Comparator.comparing(Examen::horaInicio))
                .toList();
    }

    @Override
    public Agenda obtenerAgenda(String sedeId, String gradoId, LocalDate fecha) {
        return agendas.getOrDefault(Agenda.clave(sedeId, gradoId, fecha), Agenda.vacia(sedeId, gradoId, fecha));
    }

    @Override
    public void guardar(Examen examen, List<Agenda> modificadas) {
        if (antesDeGuardar != null) {
            Runnable accion = antesDeGuardar;
            antesDeGuardar = null;
            accion.run();
        }
        if (conflictosSimulados > 0) {
            conflictosSimulados--;
            throw new ConcurrenciaException("Conflicto simulado", null);
        }
        for (Agenda agenda : modificadas) {
            Agenda guardada = agendas.get(agenda.clave());
            long versionActual = guardada == null ? 0 : guardada.version();
            if (versionActual != agenda.version()) {
                throw new ConcurrenciaException("La agenda " + agenda.clave() + " cambió", null);
            }
        }
        examenes.put(examen.id(), examen);
        for (Agenda agenda : modificadas) {
            agendas.put(agenda.clave(), new Agenda(agenda.sedeId(), agenda.gradoId(), agenda.fecha(),
                    agenda.version() + 1, agenda.bloques()));
        }
        escrituras++;
    }

    public void simularConflictos(int veces) {
        this.conflictosSimulados = veces;
    }

    public void antesDeLaProximaEscritura(Runnable accion) {
        this.antesDeGuardar = accion;
    }

    public int escrituras() {
        return escrituras;
    }

    public int totalDeExamenes() {
        return examenes.size();
    }
}
