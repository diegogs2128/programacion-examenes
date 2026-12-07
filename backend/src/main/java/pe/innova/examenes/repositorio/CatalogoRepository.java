package pe.innova.examenes.repositorio;

import pe.innova.examenes.modelo.Catalogo;
import pe.innova.examenes.modelo.TipoCatalogo;

import java.util.List;
import java.util.Optional;

public interface CatalogoRepository {

    Optional<Catalogo> buscar(TipoCatalogo tipo, String id);

    List<Catalogo> listar(TipoCatalogo tipo);
}
