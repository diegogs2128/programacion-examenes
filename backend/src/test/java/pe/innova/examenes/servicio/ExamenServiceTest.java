package pe.innova.examenes.servicio;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import pe.innova.examenes.apoyo.CatalogoRepositoryEnMemoria;
import pe.innova.examenes.apoyo.ExamenRepositoryEnMemoria;
import pe.innova.examenes.modelo.EstadoExamen;
import pe.innova.examenes.modelo.Examen;
import pe.innova.examenes.servicio.ErrorDominio.ErrorCampo;
import pe.innova.examenes.servicio.ErrorDominio.Tipo;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExamenServiceTest {

    private static final ZoneId LIMA = ZoneId.of("America/Lima");
    private static final Instant AHORA = Instant.parse("2026-12-10T15:00:00Z");

    private static final String HOY = "2026-12-10";
    private static final String MANANA = "2026-12-11";
    private static final String PASADO_MANANA = "2026-12-12";

    private ExamenRepositoryEnMemoria examenes;
    private ExamenService servicio;

    @BeforeEach
    void preparar() {
        examenes = new ExamenRepositoryEnMemoria();
        servicio = servicioCon(Clock.fixed(AHORA, LIMA));
    }

    private ExamenService servicioCon(Clock reloj) {
        return new ExamenService(examenes, CatalogoRepositoryEnMemoria.conDatosDePrueba(), reloj);
    }

    private static DatosProgramacion datos(String sede, String grado, String curso, String fecha, String hora, Integer duracion) {
        return new DatosProgramacion(sede, grado, curso, fecha, hora, duracion);
    }

    private Examen programar(String fecha, String hora, int duracion) {
        return servicio.programar(datos("SEDE-01", "GRADO-01", "CURSO-01", fecha, hora, duracion));
    }

    private static ErrorDominio falla(Runnable accion) {
        return assertThrows(ErrorDominio.class, accion::run);
    }

    private static void assertError(ErrorDominio error, Tipo tipo, String codigo) {
        assertEquals(codigo, error.codigo());
        assertEquals(tipo, error.tipo());
    }

    private static List<String> campos(ErrorDominio error) {
        return error.errores().stream().map(ErrorCampo::campo).toList();
    }

    @Nested
    @DisplayName("Programar")
    class Programar {

        @Test
        void guardaElExamenComoProgramado() {
            Examen examen = programar(MANANA, "08:00", 90);

            assertNotNull(examen.id());
            assertEquals(EstadoExamen.PROGRAMADO, examen.estado());
            assertEquals(LocalDate.parse(MANANA), examen.fecha());
            assertEquals(LocalTime.of(8, 0), examen.horaInicio());
            assertEquals(90, examen.duracionMinutos());
            assertEquals(examen, servicio.obtener(examen.id()));
        }

        @ParameterizedTest
        @CsvSource({
                "SEDE-99,  GRADO-01, CURSO-01, SEDE_NO_EXISTE,  sedeId",
                "SEDE-01,  GRADO-99, CURSO-01, GRADO_NO_EXISTE, gradoId",
                "SEDE-01,  GRADO-01, CURSO-99, CURSO_NO_EXISTE, cursoId"})
        void rechazaSedeGradoOCursoQueNoExisten(String sede, String grado, String curso, String codigo, String campo) {
            ErrorDominio error = falla(() -> servicio.programar(datos(sede, grado, curso, MANANA, "08:00", 60)));

            assertError(error, Tipo.DATOS_INVALIDOS, codigo);
            assertEquals(List.of(campo), campos(error));
            assertEquals(0, examenes.totalDeExamenes());
        }

        @Test
        void rechazaUnaFechaPasada() {
            assertError(falla(() -> programar("2026-12-09", "08:00", 60)), Tipo.DATOS_INVALIDOS, "FECHA_PASADA");
        }

        @ParameterizedTest
        @ValueSource(strings = {"09:00", "10:00"})
        void rechazaHoyAUnaHoraQueYaPaso(String hora) {
            assertError(falla(() -> programar(HOY, hora, 60)), Tipo.DATOS_INVALIDOS, "HORA_PASADA");
        }

        @Test
        void aceptaHoyAUnaHoraFutura() {
            assertEquals(EstadoExamen.PROGRAMADO, programar(HOY, "10:01", 60).estado());
        }

        @Test
        void hoySeCalculaEnLaZonaHorariaDeLaSedeYNoEnUtc() {
            servicio = servicioCon(Clock.fixed(Instant.parse("2026-12-11T02:00:00Z"), LIMA));

            assertEquals(EstadoExamen.PROGRAMADO, programar(HOY, "22:00", 60).estado());
            assertError(falla(() -> programar("2026-12-09", "22:00", 60)), Tipo.DATOS_INVALIDOS, "FECHA_PASADA");
        }

        @Test
        void exigeTodosLosCampos() {
            ErrorDominio error = falla(() -> servicio.programar(datos(null, " ", null, null, "", null)));

            assertError(error, Tipo.DATOS_INVALIDOS, "DATOS_INVALIDOS");
            assertEquals(List.of("sedeId", "gradoId", "cursoId", "fecha", "horaInicio", "duracionMinutos"), campos(error));
        }

        @ParameterizedTest
        @CsvSource({
                "10/12/2026, 08:00",
                "2026-02-30, 08:00",
                "2026-12-11, 25:00",
                "2026-12-11, 8am",
                "2026-12-11, 08:00:30"})
        void rechazaFechasYHorasMalFormadas(String fecha, String hora) {
            ErrorDominio error = falla(() -> programar(fecha, hora, 60));

            assertError(error, Tipo.DATOS_INVALIDOS, "DATOS_INVALIDOS");
            assertEquals(1, error.errores().size());
        }

        @ParameterizedTest
        @ValueSource(ints = {-30, 0, 14, 481})
        void rechazaDuracionesFueraDeRango(int duracion) {
            ErrorDominio error = falla(() -> programar(MANANA, "08:00", duracion));

            assertEquals(List.of("duracionMinutos"), campos(error));
        }

        @ParameterizedTest
        @ValueSource(ints = {15, 480})
        void aceptaLosLimitesDeDuracion(int duracion) {
            assertEquals(duracion, programar(MANANA, "08:00", duracion).duracionMinutos());
        }

        @Test
        void elExamenDebeTerminarElMismoDia() {
            assertEquals(List.of("duracionMinutos"), campos(falla(() -> programar(MANANA, "23:30", 60))));
            assertEquals(60, programar(MANANA, "23:00", 60).duracionMinutos());
        }
    }

    @Nested
    @DisplayName("Cruce de horarios")
    class CruceDeHorarios {

        @BeforeEach
        void examenDe8a930() {
            programar(MANANA, "08:00", 90);
        }

        @ParameterizedTest(name = "{0} durante {1} min")
        @CsvSource({
                "09:00, 60",
                "07:00, 90",
                "08:30, 30",
                "07:00, 240",
                "08:00, 90"})
        void rechazaUnExamenDelMismoGradoYSedeQueSeCruza(String hora, int duracion) {
            ErrorDominio error = falla(() -> programar(MANANA, hora, duracion));

            assertError(error, Tipo.CONFLICTO, "CRUCE_DE_HORARIO");
            assertTrue(error.getMessage().contains("08:00 a 09:30"), error.getMessage());
            assertEquals(1, examenes.totalDeExamenes());
        }

        @Test
        void permiteExamenesConsecutivos() {
            programar(MANANA, "09:30", 60);
            programar(MANANA, "07:00", 60);

            assertEquals(3, examenes.totalDeExamenes());
        }

        @Test
        void elCruceNoDependeDelCurso() {
            ErrorDominio error = falla(() ->
                    servicio.programar(datos("SEDE-01", "GRADO-01", "CURSO-02", MANANA, "08:30", 60)));

            assertError(error, Tipo.CONFLICTO, "CRUCE_DE_HORARIO");
        }

        @Test
        void permiteElMismoHorarioEnOtroGradoOtraSedeUOtroDia() {
            servicio.programar(datos("SEDE-01", "GRADO-02", "CURSO-01", MANANA, "08:00", 90));
            servicio.programar(datos("SEDE-02", "GRADO-01", "CURSO-01", MANANA, "08:00", 90));
            programar(PASADO_MANANA, "08:00", 90);

            assertEquals(4, examenes.totalDeExamenes());
        }
    }

    @Nested
    @DisplayName("Editar")
    class Editar {

        @Test
        void cambiaSoloLosCamposEnviados() {
            Examen original = programar(MANANA, "08:00", 90);

            Examen editado = servicio.editar(original.id(), DatosEdicion.de(null, "10:00", null));

            assertEquals(LocalTime.of(10, 0), editado.horaInicio());
            assertEquals(original.fecha(), editado.fecha());
            assertEquals(90, editado.duracionMinutos());
            assertEquals(editado, servicio.obtener(original.id()));
        }

        @Test
        void vuelveAValidarElCruce() {
            programar(MANANA, "08:00", 90);
            Examen otro = programar(MANANA, "11:00", 60);

            ErrorDominio error = falla(() -> servicio.editar(otro.id(), DatosEdicion.de(null, "09:00", null)));

            assertError(error, Tipo.CONFLICTO, "CRUCE_DE_HORARIO");
            assertEquals(LocalTime.of(11, 0), servicio.obtener(otro.id()).horaInicio());
        }

        @Test
        void unExamenNoSeCruzaConsigoMismo() {
            Examen examen = programar(MANANA, "08:00", 90);

            Examen editado = servicio.editar(examen.id(), DatosEdicion.de(null, "08:30", 120));

            assertEquals(120, editado.duracionMinutos());
        }

        @Test
        void alCambiarDeFechaLiberaElHorarioAnteriorYOcupaElNuevo() {
            Examen examen = programar(MANANA, "08:00", 90);

            servicio.editar(examen.id(), DatosEdicion.de(PASADO_MANANA, null, null));

            programar(MANANA, "08:00", 90);
            assertError(falla(() -> programar(PASADO_MANANA, "08:30", 30)), Tipo.CONFLICTO, "CRUCE_DE_HORARIO");
        }

        @Test
        void rechazaMoverloAUnaFechaPasada() {
            Examen examen = programar(MANANA, "08:00", 90);

            assertError(falla(() -> servicio.editar(examen.id(), DatosEdicion.de("2026-12-01", null, null))),
                    Tipo.DATOS_INVALIDOS, "FECHA_PASADA");
        }

        @Test
        void rechazaEditarUnExamenCancelado() {
            Examen examen = programar(MANANA, "08:00", 90);
            servicio.cancelar(examen.id());

            assertError(falla(() -> servicio.editar(examen.id(), DatosEdicion.de(null, "10:00", null))),
                    Tipo.CONFLICTO, "EXAMEN_CANCELADO");
        }

        @Test
        void rechazaCambiarSedeGradoOCurso() {
            Examen examen = programar(MANANA, "08:00", 90);

            ErrorDominio error = falla(() -> servicio.editar(examen.id(),
                    new DatosEdicion(null, "10:00", null, "SEDE-02", null, null)));

            assertError(error, Tipo.DATOS_INVALIDOS, "CAMPO_NO_EDITABLE");
            assertEquals(List.of("sedeId"), campos(error));
        }

        @Test
        void aceptaSedeGradoYCursoSiNoCambian() {
            Examen examen = programar(MANANA, "08:00", 90);

            Examen editado = servicio.editar(examen.id(),
                    new DatosEdicion(null, "10:00", null, "SEDE-01", "GRADO-01", "CURSO-01"));

            assertEquals(LocalTime.of(10, 0), editado.horaInicio());
        }

        @Test
        void exigeAlMenosUnCampo() {
            Examen examen = programar(MANANA, "08:00", 90);

            assertError(falla(() -> servicio.editar(examen.id(), DatosEdicion.de(null, null, null))),
                    Tipo.DATOS_INVALIDOS, "SIN_CAMBIOS");
        }

        @Test
        void siLosValoresSonIgualesNoEscribe() {
            Examen examen = programar(MANANA, "08:00", 90);
            int escriturasAntes = examenes.escrituras();

            Examen resultado = servicio.editar(examen.id(), DatosEdicion.de(MANANA, "08:00", 90));

            assertSame(examen, resultado);
            assertEquals(escriturasAntes, examenes.escrituras());
        }

        @Test
        void elHorarioEditadoTambienDebeTerminarElMismoDia() {
            Examen examen = programar(MANANA, "08:00", 90);

            assertEquals(List.of("duracionMinutos"),
                    campos(falla(() -> servicio.editar(examen.id(), DatosEdicion.de(null, "23:00", null)))));
        }

        @Test
        void fallaSiElExamenNoExiste() {
            assertError(falla(() -> servicio.editar("no-existe", DatosEdicion.de(null, "10:00", null))),
                    Tipo.NO_ENCONTRADO, "EXAMEN_NO_ENCONTRADO");
        }
    }

    @Nested
    @DisplayName("Cancelar")
    class Cancelar {

        @Test
        void cambiaElEstadoSinBorrarElExamen() {
            Examen examen = programar(MANANA, "08:00", 90);

            Examen cancelado = servicio.cancelar(examen.id());

            assertEquals(EstadoExamen.CANCELADO, cancelado.estado());
            assertEquals(EstadoExamen.CANCELADO, servicio.obtener(examen.id()).estado());
            assertEquals(1, examenes.totalDeExamenes());
        }

        @Test
        void cancelarDosVecesNoFallaNiVuelveAEscribir() {
            Examen examen = programar(MANANA, "08:00", 90);
            servicio.cancelar(examen.id());
            int escriturasAntes = examenes.escrituras();

            assertEquals(EstadoExamen.CANCELADO, servicio.cancelar(examen.id()).estado());
            assertEquals(escriturasAntes, examenes.escrituras());
        }

        @Test
        void dejaLibreElHorario() {
            Examen examen = programar(MANANA, "08:00", 90);
            servicio.cancelar(examen.id());

            assertEquals(EstadoExamen.PROGRAMADO, programar(MANANA, "08:00", 90).estado());
        }

        @Test
        void fallaSiElExamenNoExiste() {
            assertError(falla(() -> servicio.cancelar("no-existe")), Tipo.NO_ENCONTRADO, "EXAMEN_NO_ENCONTRADO");
        }
    }

    @Nested
    @DisplayName("Listar")
    class Listar {

        @Test
        void devuelveLosExamenesDeLaSedeYFechaOrdenadosPorHoraIncluyendoCancelados() {
            Examen tarde = programar(MANANA, "14:00", 60);
            Examen temprano = programar(MANANA, "08:00", 60);
            Examen cancelado = servicio.cancelar(
                    servicio.programar(datos("SEDE-01", "GRADO-02", "CURSO-02", MANANA, "10:00", 60)).id());
            programar(PASADO_MANANA, "08:00", 60);
            servicio.programar(datos("SEDE-02", "GRADO-01", "CURSO-01", MANANA, "08:00", 60));

            List<Examen> lista = servicio.listar("SEDE-01", MANANA);

            assertEquals(List.of(temprano.id(), cancelado.id(), tarde.id()), lista.stream().map(Examen::id).toList());
        }

        @Test
        void exigeSedeYFecha() {
            assertEquals(List.of("sedeId", "fecha"), campos(falla(() -> servicio.listar(null, null))));
            assertEquals(List.of("fecha"), campos(falla(() -> servicio.listar("SEDE-01", "mañana"))));
        }

        @Test
        void rechazaUnaSedeQueNoExiste() {
            assertError(falla(() -> servicio.listar("SEDE-99", MANANA)), Tipo.DATOS_INVALIDOS, "SEDE_NO_EXISTE");
        }
    }

    @Nested
    @DisplayName("Peticiones simultáneas")
    class Concurrencia {

        @Test
        void reintentaCuandoLaAgendaCambioAMitadDeCamino() {
            examenes.simularConflictos(2);

            assertEquals(EstadoExamen.PROGRAMADO, programar(MANANA, "08:00", 90).estado());
        }

        @Test
        void siOtraPeticionGanaElHorarioLaSegundaRecibeElCruce() {
            ExamenService otraPeticion = servicioCon(Clock.fixed(AHORA, LIMA));
            examenes.antesDeLaProximaEscritura(() ->
                    otraPeticion.programar(datos("SEDE-01", "GRADO-01", "CURSO-02", MANANA, "08:30", 60)));

            ErrorDominio error = falla(() -> programar(MANANA, "08:00", 90));

            assertError(error, Tipo.CONFLICTO, "CRUCE_DE_HORARIO");
            assertEquals(1, examenes.totalDeExamenes());
        }

        @Test
        void seRindeTrasTresIntentos() {
            examenes.simularConflictos(3);

            assertError(falla(() -> programar(MANANA, "08:00", 90)), Tipo.CONFLICTO, "CONFLICTO_DE_CONCURRENCIA");
            assertEquals(0, examenes.totalDeExamenes());
        }
    }
}
