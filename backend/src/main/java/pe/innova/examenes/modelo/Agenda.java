package pe.innova.examenes.modelo;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public record Agenda(String sedeId, String gradoId, LocalDate fecha, long version, List<Bloque> bloques) {

    public Agenda {
        bloques = List.copyOf(bloques);
    }

    public static Agenda vacia(String sedeId, String gradoId, LocalDate fecha) {
        return new Agenda(sedeId, gradoId, fecha, 0, List.of());
    }

    public static String clave(String sedeId, String gradoId, LocalDate fecha) {
        return sedeId + "#" + gradoId + "#" + fecha;
    }

    public String clave() {
        return clave(sedeId, gradoId, fecha);
    }

    public Optional<Bloque> cruceCon(Bloque candidato) {
        return bloques.stream()
                .filter(b -> !b.examenId().equals(candidato.examenId()))
                .filter(b -> b.seCruzaCon(candidato))
                .findFirst();
    }

    public Agenda con(Bloque bloque) {
        List<Bloque> nuevos = new ArrayList<>(sin(bloque.examenId()).bloques);
        nuevos.add(bloque);
        return new Agenda(sedeId, gradoId, fecha, version, nuevos);
    }

    public Agenda sin(String examenId) {
        List<Bloque> nuevos = bloques.stream().filter(b -> !b.examenId().equals(examenId)).toList();
        return new Agenda(sedeId, gradoId, fecha, version, nuevos);
    }
}
