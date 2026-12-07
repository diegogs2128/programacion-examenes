package pe.innova.examenes.modelo;

public record Bloque(String examenId, int inicio, int fin) {

    public static Bloque de(Examen examen) {
        return new Bloque(examen.id(), examen.inicioEnMinutos(), examen.finEnMinutos());
    }

    public boolean seCruzaCon(Bloque otro) {
        return inicio < otro.fin && otro.inicio < fin;
    }

    public static String comoHora(int minutos) {
        return "%02d:%02d".formatted(minutos / 60, minutos % 60);
    }
}
