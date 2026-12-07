package pe.innova.examenes.http;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import pe.innova.examenes.apoyo.CatalogoRepositoryEnMemoria;
import pe.innova.examenes.apoyo.ExamenRepositoryEnMemoria;
import pe.innova.examenes.apoyo.Solicitudes;
import pe.innova.examenes.servicio.ExamenService;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Base64;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiHandlerTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String FECHA = "2026-12-11";

    private ApiHandler handler;

    @BeforeEach
    void preparar() {
        CatalogoRepositoryEnMemoria catalogos = CatalogoRepositoryEnMemoria.conDatosDePrueba();
        Clock reloj = Clock.fixed(Instant.parse("2026-12-10T15:00:00Z"), ZoneId.of("America/Lima"));
        handler = new ApiHandler(new ExamenService(new ExamenRepositoryEnMemoria(), catalogos, reloj), catalogos);
    }

    private APIGatewayProxyResponseEvent llamar(APIGatewayProxyRequestEvent solicitud) {
        return handler.handleRequest(solicitud, null);
    }

    private static JsonNode json(APIGatewayProxyResponseEvent respuesta) throws Exception {
        return JSON.readTree(respuesta.getBody());
    }

    private JsonNode programar(String hora, int duracion) throws Exception {
        APIGatewayProxyResponseEvent respuesta = llamar(Solicitudes.post("/examenes",
                Solicitudes.examen("SEDE-01", "GRADO-01", "CURSO-01", FECHA, hora, duracion)));
        assertEquals(201, respuesta.getStatusCode(), respuesta.getBody());
        return json(respuesta);
    }

    @Test
    void postProgramaYDevuelve201ConElExamen() throws Exception {
        APIGatewayProxyResponseEvent respuesta = llamar(Solicitudes.post("/examenes",
                Solicitudes.examen("SEDE-01", "GRADO-01", "CURSO-01", FECHA, "08:00", 90)));

        assertEquals(201, respuesta.getStatusCode());
        JsonNode examen = json(respuesta);
        assertEquals("SEDE-01", examen.get("sedeId").asText());
        assertEquals("GRADO-01", examen.get("gradoId").asText());
        assertEquals("CURSO-01", examen.get("cursoId").asText());
        assertEquals(FECHA, examen.get("fecha").asText());
        assertEquals("08:00", examen.get("horaInicio").asText());
        assertEquals("09:30", examen.get("horaFin").asText());
        assertEquals(90, examen.get("duracionMinutos").asInt());
        assertEquals("PROGRAMADO", examen.get("estado").asText());
        assertEquals("/examenes/" + examen.get("id").asText(), respuesta.getHeaders().get("Location"));
    }

    @Test
    void todasLasRespuestasLlevanCabecerasCors() {
        APIGatewayProxyResponseEvent respuesta = llamar(Solicitudes.get("/examenes/no-existe"));

        assertEquals("*", respuesta.getHeaders().get("Access-Control-Allow-Origin"));
        assertTrue(respuesta.getHeaders().get("Content-Type").startsWith("application/json"));
    }

    @Test
    void postConJsonMalFormadoDevuelve400() throws Exception {
        for (String cuerpo : new String[]{"{no es json", "", "[1,2]", null}) {
            APIGatewayProxyResponseEvent respuesta = llamar(Solicitudes.post("/examenes", cuerpo));

            assertEquals(400, respuesta.getStatusCode());
            assertEquals("JSON_INVALIDO", json(respuesta).get("codigo").asText());
        }
    }

    @Test
    void postConTiposIncorrectosIndicaElCampo() throws Exception {
        String cuerpo = """
                {"sedeId":"SEDE-01","gradoId":"GRADO-01","cursoId":"CURSO-01",
                 "fecha":"%s","horaInicio":"08:00","duracionMinutos":"noventa"}
                """.formatted(FECHA);

        APIGatewayProxyResponseEvent respuesta = llamar(Solicitudes.post("/examenes", cuerpo));

        assertEquals(400, respuesta.getStatusCode());
        JsonNode error = json(respuesta);
        assertEquals("DATOS_INVALIDOS", error.get("codigo").asText());
        assertEquals("duracionMinutos", error.get("errores").get(0).get("campo").asText());
    }

    @Test
    void postAceptaElCuerpoEnBase64() throws Exception {
        String cuerpo = Solicitudes.examen("SEDE-01", "GRADO-01", "CURSO-01", FECHA, "08:00", 90);
        APIGatewayProxyRequestEvent solicitud = Solicitudes
                .post("/examenes", Base64.getEncoder().encodeToString(cuerpo.getBytes(StandardCharsets.UTF_8)))
                .withIsBase64Encoded(true);

        assertEquals(201, llamar(solicitud).getStatusCode());
    }

    @Test
    void postConCruceDevuelve409() throws Exception {
        programar("08:00", 90);

        APIGatewayProxyResponseEvent respuesta = llamar(Solicitudes.post("/examenes",
                Solicitudes.examen("SEDE-01", "GRADO-01", "CURSO-02", FECHA, "09:00", 60)));

        assertEquals(409, respuesta.getStatusCode());
        assertEquals("CRUCE_DE_HORARIO", json(respuesta).get("codigo").asText());
    }

    @Test
    void postConFechaPasadaOSedeInexistenteDevuelve400() throws Exception {
        APIGatewayProxyResponseEvent pasada = llamar(Solicitudes.post("/examenes",
                Solicitudes.examen("SEDE-01", "GRADO-01", "CURSO-01", "2026-12-01", "08:00", 90)));
        APIGatewayProxyResponseEvent sinSede = llamar(Solicitudes.post("/examenes",
                Solicitudes.examen("SEDE-99", "GRADO-01", "CURSO-01", FECHA, "08:00", 90)));

        assertEquals(400, pasada.getStatusCode());
        assertEquals("FECHA_PASADA", json(pasada).get("codigo").asText());
        assertEquals(400, sinSede.getStatusCode());
        assertEquals("SEDE_NO_EXISTE", json(sinSede).get("codigo").asText());
    }

    @Test
    void getPorIdDevuelveElExamenO404() throws Exception {
        String id = programar("08:00", 90).get("id").asText();

        APIGatewayProxyResponseEvent encontrado = llamar(Solicitudes.get("/examenes/" + id));
        APIGatewayProxyResponseEvent inexistente = llamar(Solicitudes.get("/examenes/no-existe"));

        assertEquals(200, encontrado.getStatusCode());
        assertEquals(id, json(encontrado).get("id").asText());
        assertEquals(404, inexistente.getStatusCode());
        assertEquals("EXAMEN_NO_ENCONTRADO", json(inexistente).get("codigo").asText());
    }

    @Test
    void getListaPorSedeYFecha() throws Exception {
        programar("14:00", 60);
        programar("08:00", 60);

        APIGatewayProxyResponseEvent respuesta = llamar(
                Solicitudes.get("/examenes", Map.of("sedeId", "SEDE-01", "fecha", FECHA)));

        assertEquals(200, respuesta.getStatusCode());
        JsonNode lista = json(respuesta);
        assertEquals(2, lista.size());
        assertEquals("08:00", lista.get(0).get("horaInicio").asText());
        assertEquals("14:00", lista.get(1).get("horaInicio").asText());
    }

    @Test
    void getListaSinParametrosDevuelve400() throws Exception {
        APIGatewayProxyResponseEvent respuesta = llamar(Solicitudes.get("/examenes"));

        assertEquals(400, respuesta.getStatusCode());
        assertEquals(2, json(respuesta).get("errores").size());
    }

    @Test
    void putEditaElHorario() throws Exception {
        String id = programar("08:00", 90).get("id").asText();

        APIGatewayProxyResponseEvent respuesta = llamar(
                Solicitudes.put("/examenes/" + id, "{\"horaInicio\":\"10:00\",\"duracionMinutos\":45}"));

        assertEquals(200, respuesta.getStatusCode());
        JsonNode examen = json(respuesta);
        assertEquals("10:00", examen.get("horaInicio").asText());
        assertEquals("10:45", examen.get("horaFin").asText());
        assertEquals(FECHA, examen.get("fecha").asText());
    }

    @Test
    void putSobreUnExamenInexistenteDevuelve404() {
        assertEquals(404, llamar(Solicitudes.put("/examenes/no-existe", "{\"horaInicio\":\"10:00\"}")).getStatusCode());
    }

    @Test
    void deleteCancelaPeroNoBorra() throws Exception {
        String id = programar("08:00", 90).get("id").asText();

        APIGatewayProxyResponseEvent cancelado = llamar(Solicitudes.delete("/examenes/" + id));

        assertEquals(200, cancelado.getStatusCode());
        assertEquals("CANCELADO", json(cancelado).get("estado").asText());
        assertEquals("CANCELADO", json(llamar(Solicitudes.get("/examenes/" + id))).get("estado").asText());
        assertEquals(409, llamar(Solicitudes.put("/examenes/" + id, "{\"horaInicio\":\"10:00\"}")).getStatusCode());
    }

    @Test
    void getCatalogosDevuelveSedesGradosYCursos() throws Exception {
        APIGatewayProxyResponseEvent respuesta = llamar(Solicitudes.get("/catalogos"));

        assertEquals(200, respuesta.getStatusCode());
        JsonNode catalogos = json(respuesta);
        assertEquals("SEDE-01", catalogos.get("sedes").get(0).get("id").asText());
        assertEquals("Sede San Miguel", catalogos.get("sedes").get(0).get("nombre").asText());
        assertEquals(2, catalogos.get("grados").size());
        assertEquals(2, catalogos.get("cursos").size());
    }

    @Test
    void rutasYMetodosDesconocidos() throws Exception {
        APIGatewayProxyResponseEvent rutaDesconocida = llamar(Solicitudes.get("/alumnos"));
        APIGatewayProxyResponseEvent metodoNoPermitido = llamar(Solicitudes.metodo("PATCH", "/examenes"));

        assertEquals(404, rutaDesconocida.getStatusCode());
        assertEquals("RUTA_NO_ENCONTRADA", json(rutaDesconocida).get("codigo").asText());
        assertEquals(405, metodoNoPermitido.getStatusCode());
    }

    @Test
    void optionsRespondeElPreflight() {
        APIGatewayProxyResponseEvent respuesta = llamar(Solicitudes.metodo("OPTIONS", "/examenes"));

        assertEquals(204, respuesta.getStatusCode());
        assertFalse(respuesta.getHeaders().get("Access-Control-Allow-Methods").isEmpty());
    }
}
