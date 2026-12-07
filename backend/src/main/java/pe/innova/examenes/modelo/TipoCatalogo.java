package pe.innova.examenes.modelo;

public enum TipoCatalogo {
    SEDE("la sede", "sedeId"),
    GRADO("el grado", "gradoId"),
    CURSO("el curso", "cursoId");

    private final String conArticulo;
    private final String campo;

    TipoCatalogo(String conArticulo, String campo) {
        this.conArticulo = conArticulo;
        this.campo = campo;
    }

    public String conArticulo() {
        return conArticulo;
    }

    public String campo() {
        return campo;
    }
}
