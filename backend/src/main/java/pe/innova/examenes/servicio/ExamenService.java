package pe.innova.examenes.servicio;

import pe.innova.examenes.modelo.Agenda;
import pe.innova.examenes.modelo.Bloque;
import pe.innova.examenes.modelo.EstadoExamen;
import pe.innova.examenes.modelo.Examen;
import pe.innova.examenes.modelo.TipoCatalogo;
import pe.innova.examenes.repositorio.CatalogoRepository;
import pe.innova.examenes.repositorio.ConcurrenciaException;
import pe.innova.examenes.repositorio.ExamenRepository;
import pe.innova.examenes.servicio.ErrorDominio.ErrorCampo;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

public class ExamenService {

    public static final int DURACION_MINIMA = 15;
    public static final int DURACION_MAXIMA = 480;

    private static final int MINUTOS_DEL_DIA = 24 * 60;
    private static final int MAX_INTENTOS = 3;

    private final ExamenRepository examenes;
    private final CatalogoRepository catalogos;
    private final Clock reloj;

    public ExamenService(ExamenRepository examenes, CatalogoRepository catalogos, Clock reloj) {
        this.examenes = examenes;
        this.catalogos = catalogos;
        this.reloj = reloj;
    }

    public Examen programar(DatosProgramacion datos) {
        List<ErrorCampo> errores = new ArrayList<>();
        String sedeId = requerido(datos.sedeId(), "sedeId", errores);
        String gradoId = requerido(datos.gradoId(), "gradoId", errores);
        String cursoId = requerido(datos.cursoId(), "cursoId", errores);
        LocalDate fecha = leerFecha(datos.fecha(), true, errores);
        LocalTime hora = leerHora(datos.horaInicio(), true, errores);
        Integer duracion = leerDuracion(datos.duracionMinutos(), true, errores);
        if (hora != null && duracion != null) {
            validarQueTerminaElMismoDia(hora, duracion, errores);
        }
        lanzarSiHay(errores);

        validarQueNoEsPasado(fecha, hora);
        validarQueExiste(TipoCatalogo.SEDE, sedeId);
        validarQueExiste(TipoCatalogo.GRADO, gradoId);
        validarQueExiste(TipoCatalogo.CURSO, cursoId);

        return conReintentos(() -> {
            Instant ahora = ahora();
            Examen examen = new Examen(UUID.randomUUID().toString(), sedeId, gradoId, cursoId,
                    fecha, hora, duracion, EstadoExamen.PROGRAMADO, ahora, ahora);
            Bloque bloque = Bloque.de(examen);

            Agenda agenda = examenes.obtenerAgenda(sedeId, gradoId, fecha);
            validarSinCruce(agenda, bloque);
            examenes.guardar(examen, List.of(agenda.con(bloque)));
            return examen;
        });
    }

    public Examen editar(String id, DatosEdicion datos) {
        List<ErrorCampo> errores = new ArrayList<>();
        LocalDate nuevaFecha = leerFecha(datos.fecha(), false, errores);
        LocalTime nuevaHora = leerHora(datos.horaInicio(), false, errores);
        Integer nuevaDuracion = leerDuracion(datos.duracionMinutos(), false, errores);
        lanzarSiHay(errores);
        if (nuevaFecha == null && nuevaHora == null && nuevaDuracion == null) {
            throw ErrorDominio.solicitudInvalida("SIN_CAMBIOS",
                    "Envía al menos uno de estos campos: fecha, horaInicio, duracionMinutos.");
        }

        return conReintentos(() -> {
            Examen actual = obtener(id);
            if (actual.estaCancelado()) {
                throw ErrorDominio.conflicto("EXAMEN_CANCELADO", "No se puede editar un examen cancelado.");
            }
            validarQueNoCambia("sedeId", datos.sedeId(), actual.sedeId());
            validarQueNoCambia("gradoId", datos.gradoId(), actual.gradoId());
            validarQueNoCambia("cursoId", datos.cursoId(), actual.cursoId());

            LocalDate fecha = nuevaFecha != null ? nuevaFecha : actual.fecha();
            LocalTime hora = nuevaHora != null ? nuevaHora : actual.horaInicio();
            int duracion = nuevaDuracion != null ? nuevaDuracion : actual.duracionMinutos();
            if (fecha.equals(actual.fecha()) && hora.equals(actual.horaInicio())
                    && duracion == actual.duracionMinutos()) {
                return actual;
            }

            List<ErrorCampo> erroresDeHorario = new ArrayList<>();
            validarQueTerminaElMismoDia(hora, duracion, erroresDeHorario);
            lanzarSiHay(erroresDeHorario);
            validarQueNoEsPasado(fecha, hora);

            Examen editado = actual.conHorario(fecha, hora, duracion, ahora());
            Bloque bloque = Bloque.de(editado);
            Agenda destino = examenes.obtenerAgenda(actual.sedeId(), actual.gradoId(), fecha);
            validarSinCruce(destino, bloque);

            List<Agenda> agendas = new ArrayList<>();
            if (!fecha.equals(actual.fecha())) {
                agendas.add(examenes.obtenerAgenda(actual.sedeId(), actual.gradoId(), actual.fecha()).sin(id));
            }
            agendas.add(destino.con(bloque));
            examenes.guardar(editado, agendas);
            return editado;
        });
    }

    public Examen obtener(String id) {
        if (id == null || id.isBlank()) {
            throw noExiste(id);
        }
        return examenes.buscarPorId(id).orElseThrow(() -> noExiste(id));
    }

    public List<Examen> listar(String sedeId, String fechaTexto) {
        List<ErrorCampo> errores = new ArrayList<>();
        String sede = requerido(sedeId, "sedeId", errores);
        LocalDate fecha = leerFecha(fechaTexto, true, errores);
        lanzarSiHay(errores);
        validarQueExiste(TipoCatalogo.SEDE, sede);
        return examenes.listarPorSedeYFecha(sede, fecha);
    }

    public Examen cancelar(String id) {
        return conReintentos(() -> {
            Examen actual = obtener(id);
            if (actual.estaCancelado()) {
                return actual;
            }
            Examen cancelado = actual.cancelado(ahora());
            Agenda agenda = examenes.obtenerAgenda(actual.sedeId(), actual.gradoId(), actual.fecha());
            examenes.guardar(cancelado, List.of(agenda.sin(id)));
            return cancelado;
        });
    }

    private void validarQueNoEsPasado(LocalDate fecha, LocalTime hora) {
        LocalDateTime ahora = LocalDateTime.now(reloj);
        if (fecha.isBefore(ahora.toLocalDate())) {
            throw ErrorDominio.datoInvalido("FECHA_PASADA", "fecha",
                    "No se puede programar un examen en una fecha pasada (hoy es %s).".formatted(ahora.toLocalDate()));
        }
        if (!LocalDateTime.of(fecha, hora).isAfter(ahora)) {
            throw ErrorDominio.datoInvalido("HORA_PASADA", "horaInicio",
                    "La hora de inicio ya pasó: para hoy debe ser posterior a las %s."
                            .formatted(ahora.toLocalTime().truncatedTo(ChronoUnit.MINUTES)));
        }
    }

    private void validarQueExiste(TipoCatalogo tipo, String id) {
        if (catalogos.buscar(tipo, id).isEmpty()) {
            throw ErrorDominio.datoInvalido(tipo.name() + "_NO_EXISTE", tipo.campo(),
                    "No existe %s con id '%s'.".formatted(tipo.conArticulo(), id));
        }
    }

    private static void validarSinCruce(Agenda agenda, Bloque bloque) {
        agenda.cruceCon(bloque).ifPresent(cruce -> {
            throw ErrorDominio.conflicto("CRUCE_DE_HORARIO",
                    "El grado ya tiene un examen de %s a %s en esa sede y fecha (examen %s)."
                            .formatted(Bloque.comoHora(cruce.inicio()), Bloque.comoHora(cruce.fin()), cruce.examenId()));
        });
    }

    private static void validarQueTerminaElMismoDia(LocalTime hora, int duracion, List<ErrorCampo> errores) {
        int inicio = hora.getHour() * 60 + hora.getMinute();
        if (inicio + duracion > MINUTOS_DEL_DIA) {
            errores.add(new ErrorCampo("duracionMinutos",
                    "El examen debe terminar el mismo día: si empieza a las %s puede durar como máximo %d minutos."
                            .formatted(Bloque.comoHora(inicio), MINUTOS_DEL_DIA - inicio)));
        }
    }

    private static void validarQueNoCambia(String campo, String enviado, String actual) {
        if (enviado != null && !enviado.isBlank() && !enviado.trim().equals(actual)) {
            throw ErrorDominio.datoInvalido("CAMPO_NO_EDITABLE", campo,
                    "No se puede cambiar %s de un examen; solo la fecha, la hora de inicio y la duración."
                            .formatted(campo));
        }
    }

    private static ErrorDominio noExiste(String id) {
        return ErrorDominio.noEncontrado("EXAMEN_NO_ENCONTRADO", "No existe un examen con id '%s'.".formatted(id));
    }

    private static String requerido(String valor, String campo, List<ErrorCampo> errores) {
        if (valor == null || valor.isBlank()) {
            errores.add(new ErrorCampo(campo, "Es obligatorio."));
            return null;
        }
        return valor.trim();
    }

    private static LocalDate leerFecha(String valor, boolean obligatoria, List<ErrorCampo> errores) {
        if (valor == null || valor.isBlank()) {
            if (obligatoria) {
                errores.add(new ErrorCampo("fecha", "Es obligatoria."));
            }
            return null;
        }
        try {
            return LocalDate.parse(valor.trim());
        } catch (DateTimeParseException e) {
            errores.add(new ErrorCampo("fecha", "Debe ser una fecha válida con formato AAAA-MM-DD."));
            return null;
        }
    }

    private static LocalTime leerHora(String valor, boolean obligatoria, List<ErrorCampo> errores) {
        if (valor == null || valor.isBlank()) {
            if (obligatoria) {
                errores.add(new ErrorCampo("horaInicio", "Es obligatoria."));
            }
            return null;
        }
        try {
            LocalTime hora = LocalTime.parse(valor.trim());
            if (hora.getSecond() == 0 && hora.getNano() == 0) {
                return hora;
            }
        } catch (DateTimeParseException e) {
        }
        errores.add(new ErrorCampo("horaInicio", "Debe ser una hora válida con formato HH:mm (24 horas)."));
        return null;
    }

    private static Integer leerDuracion(Integer valor, boolean obligatoria, List<ErrorCampo> errores) {
        if (valor == null) {
            if (obligatoria) {
                errores.add(new ErrorCampo("duracionMinutos", "Es obligatoria."));
            }
            return null;
        }
        if (valor < DURACION_MINIMA || valor > DURACION_MAXIMA) {
            errores.add(new ErrorCampo("duracionMinutos",
                    "Debe estar entre %d y %d minutos.".formatted(DURACION_MINIMA, DURACION_MAXIMA)));
            return null;
        }
        return valor;
    }

    private static void lanzarSiHay(List<ErrorCampo> errores) {
        if (!errores.isEmpty()) {
            throw ErrorDominio.datosInvalidos(errores);
        }
    }

    private Instant ahora() {
        return reloj.instant().truncatedTo(ChronoUnit.SECONDS);
    }

    private <T> T conReintentos(Supplier<T> operacion) {
        for (int intento = 1; ; intento++) {
            try {
                return operacion.get();
            } catch (ConcurrenciaException e) {
                if (intento == MAX_INTENTOS) {
                    throw ErrorDominio.conflicto("CONFLICTO_DE_CONCURRENCIA",
                            "Otra operación modificó la agenda al mismo tiempo. Vuelve a intentarlo.");
                }
            }
        }
    }
}
