package pe.innova.examenes.http;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import pe.innova.examenes.config.Configuracion;
import pe.innova.examenes.modelo.Bloque;
import pe.innova.examenes.modelo.Examen;
import pe.innova.examenes.modelo.TipoCatalogo;
import pe.innova.examenes.repositorio.CatalogoRepository;
import pe.innova.examenes.repositorio.dynamo.DynamoCatalogoRepository;
import pe.innova.examenes.repositorio.dynamo.DynamoExamenRepository;
import pe.innova.examenes.servicio.DatosEdicion;
import pe.innova.examenes.servicio.DatosProgramacion;
import pe.innova.examenes.servicio.ErrorDominio;
import pe.innova.examenes.servicio.ErrorDominio.ErrorCampo;
import pe.innova.examenes.servicio.ExamenService;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class ApiHandler implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static final Map<String, String> CABECERAS = Map.of(
            "Content-Type", "application/json; charset=utf-8",
            "Access-Control-Allow-Origin", "*",
            "Access-Control-Allow-Methods", "GET,POST,PUT,DELETE,OPTIONS",
            "Access-Control-Allow-Headers", "Content-Type");

    private final ExamenService servicio;
    private final CatalogoRepository catalogos;

    public ApiHandler() {
        DynamoDbClient dynamo = Configuracion.clienteDynamo();
        this.catalogos = new DynamoCatalogoRepository(dynamo, Configuracion.tablaCatalogos());
        this.servicio = new ExamenService(
                new DynamoExamenRepository(dynamo, Configuracion.tablaExamenes(), Configuracion.tablaAgenda()),
                catalogos,
                Clock.system(Configuracion.zonaHoraria()));
    }

    public ApiHandler(ExamenService servicio, CatalogoRepository catalogos) {
        this.servicio = servicio;
        this.catalogos = catalogos;
    }

    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent solicitud, Context contexto) {
        try {
            return enrutar(solicitud);
        } catch (ErrorDominio e) {
            int estado = switch (e.tipo()) {
                case DATOS_INVALIDOS -> 400;
                case NO_ENCONTRADO -> 404;
                case CONFLICTO -> 409;
            };
            return error(estado, e.codigo(), e.getMessage(), e.errores());
        } catch (RuntimeException e) {
            registrar(contexto, e);
            return error(500, "ERROR_INTERNO", "Ocurrió un error inesperado.", List.of());
        }
    }

    private APIGatewayProxyResponseEvent enrutar(APIGatewayProxyRequestEvent solicitud) {
        String metodo = solicitud.getHttpMethod() == null ? "" : solicitud.getHttpMethod().toUpperCase(Locale.ROOT);
        List<String> ruta = segmentos(solicitud.getPath());

        if (metodo.equals("OPTIONS")) {
            return respuesta(204, null);
        }
        if (ruta.equals(List.of("catalogos"))) {
            return metodo.equals("GET") ? respuesta(200, catalogos()) : metodoNoPermitido(metodo);
        }
        if (ruta.equals(List.of("examenes"))) {
            return switch (metodo) {
                case "POST" -> programar(solicitud);
                case "GET" -> listar(solicitud);
                default -> metodoNoPermitido(metodo);
            };
        }
        if (ruta.size() == 2 && ruta.get(0).equals("examenes")) {
            String id = ruta.get(1);
            return switch (metodo) {
                case "GET" -> respuesta(200, aJson(servicio.obtener(id)));
                case "PUT" -> editar(id, solicitud);
                case "DELETE" -> respuesta(200, aJson(servicio.cancelar(id)));
                default -> metodoNoPermitido(metodo);
            };
        }
        return error(404, "RUTA_NO_ENCONTRADA", "No existe la ruta " + solicitud.getPath() + ".", List.of());
    }

    private Map<String, Object> catalogos() {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("sedes", catalogos.listar(TipoCatalogo.SEDE));
        json.put("grados", catalogos.listar(TipoCatalogo.GRADO));
        json.put("cursos", catalogos.listar(TipoCatalogo.CURSO));
        return json;
    }

    private APIGatewayProxyResponseEvent programar(APIGatewayProxyRequestEvent solicitud) {
        JsonNode cuerpo = cuerpo(solicitud);
        List<ErrorCampo> errores = new ArrayList<>();
        DatosProgramacion datos = new DatosProgramacion(
                texto(cuerpo, "sedeId", errores),
                texto(cuerpo, "gradoId", errores),
                texto(cuerpo, "cursoId", errores),
                texto(cuerpo, "fecha", errores),
                texto(cuerpo, "horaInicio", errores),
                entero(cuerpo, "duracionMinutos", errores));
        lanzarSiHay(errores);

        Examen examen = servicio.programar(datos);
        APIGatewayProxyResponseEvent respuesta = respuesta(201, aJson(examen));
        Map<String, String> cabeceras = new HashMap<>(respuesta.getHeaders());
        cabeceras.put("Location", "/examenes/" + examen.id());
        return respuesta.withHeaders(cabeceras);
    }

    private APIGatewayProxyResponseEvent listar(APIGatewayProxyRequestEvent solicitud) {
        Map<String, String> consulta = solicitud.getQueryStringParameters();
        String sedeId = consulta == null ? null : consulta.get("sedeId");
        String fecha = consulta == null ? null : consulta.get("fecha");
        return respuesta(200, servicio.listar(sedeId, fecha).stream().map(ApiHandler::aJson).toList());
    }

    private APIGatewayProxyResponseEvent editar(String id, APIGatewayProxyRequestEvent solicitud) {
        JsonNode cuerpo = cuerpo(solicitud);
        List<ErrorCampo> errores = new ArrayList<>();
        DatosEdicion datos = new DatosEdicion(
                texto(cuerpo, "fecha", errores),
                texto(cuerpo, "horaInicio", errores),
                entero(cuerpo, "duracionMinutos", errores),
                texto(cuerpo, "sedeId", errores),
                texto(cuerpo, "gradoId", errores),
                texto(cuerpo, "cursoId", errores));
        lanzarSiHay(errores);
        return respuesta(200, aJson(servicio.editar(id, datos)));
    }

    private static JsonNode cuerpo(APIGatewayProxyRequestEvent solicitud) {
        String texto = solicitud.getBody();
        try {
            if (texto != null && Boolean.TRUE.equals(solicitud.getIsBase64Encoded())) {
                texto = new String(Base64.getDecoder().decode(texto), StandardCharsets.UTF_8);
            }
            JsonNode json = texto == null || texto.isBlank() ? null : JSON.readTree(texto);
            if (json != null && json.isObject()) {
                return json;
            }
        } catch (JsonProcessingException | IllegalArgumentException e) {
        }
        throw ErrorDominio.solicitudInvalida("JSON_INVALIDO", "El cuerpo de la solicitud debe ser un objeto JSON válido.");
    }

    private static String texto(JsonNode cuerpo, String campo, List<ErrorCampo> errores) {
        JsonNode valor = cuerpo.get(campo);
        if (valor == null || valor.isNull()) {
            return null;
        }
        if (!valor.isTextual()) {
            errores.add(new ErrorCampo(campo, "Debe ser un texto."));
            return null;
        }
        return valor.asText();
    }

    private static Integer entero(JsonNode cuerpo, String campo, List<ErrorCampo> errores) {
        JsonNode valor = cuerpo.get(campo);
        if (valor == null || valor.isNull()) {
            return null;
        }
        if (!valor.isIntegralNumber() || !valor.canConvertToInt()) {
            errores.add(new ErrorCampo(campo, "Debe ser un número entero."));
            return null;
        }
        return valor.intValue();
    }

    private static void lanzarSiHay(List<ErrorCampo> errores) {
        if (!errores.isEmpty()) {
            throw ErrorDominio.datosInvalidos(errores);
        }
    }

    private static List<String> segmentos(String ruta) {
        if (ruta == null) {
            return List.of();
        }
        return Arrays.stream(ruta.split("/"))
                .filter(s -> !s.isEmpty())
                .map(s -> URLDecoder.decode(s, StandardCharsets.UTF_8))
                .toList();
    }

    private static Map<String, Object> aJson(Examen examen) {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("id", examen.id());
        json.put("sedeId", examen.sedeId());
        json.put("gradoId", examen.gradoId());
        json.put("cursoId", examen.cursoId());
        json.put("fecha", examen.fecha().toString());
        json.put("horaInicio", examen.horaInicio().toString());
        json.put("horaFin", Bloque.comoHora(examen.finEnMinutos()));
        json.put("duracionMinutos", examen.duracionMinutos());
        json.put("estado", examen.estado().name());
        json.put("creadoEn", examen.creadoEn().toString());
        json.put("actualizadoEn", examen.actualizadoEn().toString());
        return json;
    }

    private static APIGatewayProxyResponseEvent metodoNoPermitido(String metodo) {
        return error(405, "METODO_NO_PERMITIDO", "El método " + metodo + " no está permitido en esta ruta.", List.of());
    }

    private static APIGatewayProxyResponseEvent error(int estado, String codigo, String mensaje, List<ErrorCampo> errores) {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("codigo", codigo);
        json.put("mensaje", mensaje);
        if (!errores.isEmpty()) {
            json.put("errores", errores);
        }
        return respuesta(estado, json);
    }

    private static APIGatewayProxyResponseEvent respuesta(int estado, Object cuerpo) {
        try {
            return new APIGatewayProxyResponseEvent()
                    .withStatusCode(estado)
                    .withHeaders(CABECERAS)
                    .withBody(cuerpo == null ? "" : JSON.writeValueAsString(cuerpo));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("No se pudo serializar la respuesta", e);
        }
    }

    private static void registrar(Context contexto, RuntimeException e) {
        StringWriter traza = new StringWriter();
        e.printStackTrace(new PrintWriter(traza));
        if (contexto != null && contexto.getLogger() != null) {
            contexto.getLogger().log(traza.toString());
        } else {
            System.err.println(traza);
        }
    }
}
