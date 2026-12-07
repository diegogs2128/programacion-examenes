package pe.innova.examenes.integracion;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import pe.innova.examenes.apoyo.Solicitudes;
import pe.innova.examenes.config.Configuracion;
import pe.innova.examenes.http.ApiHandler;
import pe.innova.examenes.repositorio.CatalogoRepository;
import pe.innova.examenes.repositorio.dynamo.DynamoCatalogoRepository;
import pe.innova.examenes.repositorio.dynamo.DynamoExamenRepository;
import pe.innova.examenes.servicio.ExamenService;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfSystemProperty(named = "dynamodb.endpoint", matches = ".+")
class DynamoIntegracionTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static ApiHandler handler;

    @BeforeAll
    static void conectar() {
        DynamoDbClient dynamo = Configuracion.clienteDynamo(System.getProperty("dynamodb.endpoint"));
        CatalogoRepository catalogos = new DynamoCatalogoRepository(dynamo, Configuracion.tablaCatalogos());
        handler = new ApiHandler(
                new ExamenService(
                        new DynamoExamenRepository(dynamo, Configuracion.tablaExamenes(), Configuracion.tablaAgenda()),
                        catalogos,
                        Clock.system(Configuracion.zonaHoraria())),
                catalogos);
    }

    private static String fechaLibre() {
        return LocalDate.now().plusDays(ThreadLocalRandom.current().nextInt(30, 20_000)).toString();
    }

    private static APIGatewayProxyResponseEvent llamar(APIGatewayProxyRequestEvent solicitud) {
        return handler.handleRequest(solicitud, null);
    }

    private static JsonNode json(APIGatewayProxyResponseEvent respuesta) throws Exception {
        return JSON.readTree(respuesta.getBody());
    }

    private static APIGatewayProxyResponseEvent programar(String grado, String fecha, String hora, int duracion) {
        return llamar(Solicitudes.post("/examenes", Solicitudes.examen("SEDE-01", grado, "CURSO-01", fecha, hora, duracion)));
    }

    private static JsonNode listar(String fecha) throws Exception {
        APIGatewayProxyResponseEvent respuesta = llamar(
                Solicitudes.get("/examenes", Map.of("sedeId", "SEDE-01", "fecha", fecha)));
        assertEquals(200, respuesta.getStatusCode(), respuesta.getBody());
        return json(respuesta);
    }

    @Test
    void elSeedCargoLosCatalogos() throws Exception {
        APIGatewayProxyResponseEvent respuesta = llamar(Solicitudes.get("/catalogos"));

        assertEquals(200, respuesta.getStatusCode(), respuesta.getBody());
        JsonNode catalogos = json(respuesta);
        assertEquals("SEDE-01", catalogos.get("sedes").get(0).get("id").asText());
        assertTrue(catalogos.get("grados").size() > 0);
        assertTrue(catalogos.get("cursos").size() > 0);
    }

    @Test
    void cicloCompletoDeUnExamen() throws Exception {
        String fecha = fechaLibre();
        String otraFecha = LocalDate.parse(fecha).plusDays(1).toString();

        APIGatewayProxyResponseEvent creado = programar("GRADO-01", fecha, "08:00", 90);
        assertEquals(201, creado.getStatusCode(), creado.getBody());
        String id = json(creado).get("id").asText();
        assertEquals("09:30", json(llamar(Solicitudes.get("/examenes/" + id))).get("horaFin").asText());

        assertEquals(409, programar("GRADO-01", fecha, "09:00", 60).getStatusCode());
        assertEquals(201, programar("GRADO-02", fecha, "07:00", 60).getStatusCode());

        JsonNode lista = listar(fecha);
        assertEquals(2, lista.size());
        assertEquals("07:00", lista.get(0).get("horaInicio").asText());
        assertEquals(id, lista.get(1).get("id").asText());

        APIGatewayProxyResponseEvent movido = llamar(
                Solicitudes.put("/examenes/" + id, "{\"fecha\":\"%s\",\"horaInicio\":\"10:00\"}".formatted(otraFecha)));
        assertEquals(200, movido.getStatusCode(), movido.getBody());
        assertEquals(1, listar(fecha).size());
        assertEquals(id, listar(otraFecha).get(0).get("id").asText());
        assertEquals(201, programar("GRADO-01", fecha, "08:00", 90).getStatusCode());
        assertEquals(409, programar("GRADO-01", otraFecha, "10:30", 30).getStatusCode());

        APIGatewayProxyResponseEvent cancelado = llamar(Solicitudes.delete("/examenes/" + id));
        assertEquals("CANCELADO", json(cancelado).get("estado").asText());
        assertEquals("CANCELADO", json(llamar(Solicitudes.get("/examenes/" + id))).get("estado").asText());
        assertEquals(409, llamar(Solicitudes.put("/examenes/" + id, "{\"horaInicio\":\"11:00\"}")).getStatusCode());
        assertEquals(201, programar("GRADO-01", otraFecha, "10:30", 30).getStatusCode());
        assertEquals(2, listar(otraFecha).size());
    }

    @Test
    void conPeticionesSimultaneasSoloUnaGanaElHorario() throws Exception {
        String fecha = fechaLibre();
        int peticiones = 12;
        ExecutorService hilos = Executors.newFixedThreadPool(peticiones);
        CountDownLatch salida = new CountDownLatch(1);
        try {
            List<Future<Integer>> resultados = new ArrayList<>();
            for (int i = 0; i < peticiones; i++) {
                String hora = "08:%02d".formatted(i * 5);
                Callable<Integer> tarea = () -> {
                    salida.await();
                    return programar("GRADO-03", fecha, hora, 90).getStatusCode();
                };
                resultados.add(hilos.submit(tarea));
            }
            salida.countDown();

            int creados = 0;
            for (Future<Integer> resultado : resultados) {
                int estado = resultado.get();
                assertTrue(estado == 201 || estado == 409, "Estado inesperado: " + estado);
                if (estado == 201) {
                    creados++;
                }
            }
            assertEquals(1, creados, "Solo una petición debe quedarse con el horario");
            assertEquals(1, listar(fecha).size());
        } finally {
            hilos.shutdownNow();
        }
    }
}
