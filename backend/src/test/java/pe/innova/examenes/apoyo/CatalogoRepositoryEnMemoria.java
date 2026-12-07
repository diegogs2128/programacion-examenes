package pe.innova.examenes.apoyo;

import pe.innova.examenes.modelo.Catalogo;
import pe.innova.examenes.modelo.TipoCatalogo;
import pe.innova.examenes.repositorio.CatalogoRepository;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

public class CatalogoRepositoryEnMemoria implements CatalogoRepository {

    private final Map<TipoCatalogo, Map<String, Catalogo>> datos = new EnumMap<>(TipoCatalogo.class);

    public static CatalogoRepositoryEnMemoria conDatosDePrueba() {
        return new CatalogoRepositoryEnMemoria()
                .agregar(TipoCatalogo.SEDE, "SEDE-01", "Sede San Miguel")
                .agregar(TipoCatalogo.SEDE, "SEDE-02", "Sede Los Olivos")
                .agregar(TipoCatalogo.GRADO, "GRADO-01", "1ro de Secundaria")
                .agregar(TipoCatalogo.GRADO, "GRADO-02", "2do de Secundaria")
                .agregar(TipoCatalogo.CURSO, "CURSO-01", "Matemática")
                .agregar(TipoCatalogo.CURSO, "CURSO-02", "Comunicación");
    }

    public CatalogoRepositoryEnMemoria agregar(TipoCatalogo tipo, String id, String nombre) {
        datos.computeIfAbsent(tipo, t -> new TreeMap<>()).put(id, new Catalogo(id, nombre));
        return this;
    }

    @Override
    public Optional<Catalogo> buscar(TipoCatalogo tipo, String id) {
        return Optional.ofNullable(datos.getOrDefault(tipo, Map.of()).get(id));
    }

    @Override
    public List<Catalogo> listar(TipoCatalogo tipo) {
        return List.copyOf(datos.getOrDefault(tipo, Map.of()).values());
    }
}
