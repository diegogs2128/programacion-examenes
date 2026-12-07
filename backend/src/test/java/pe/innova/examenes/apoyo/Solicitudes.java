package pe.innova.examenes.apoyo;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;

import java.util.Map;

public final class Solicitudes {

    private Solicitudes() {
    }

    public static APIGatewayProxyRequestEvent get(String ruta) {
        return new APIGatewayProxyRequestEvent().withHttpMethod("GET").withPath(ruta);
    }

    public static APIGatewayProxyRequestEvent get(String ruta, Map<String, String> consulta) {
        return get(ruta).withQueryStringParameters(consulta);
    }

    public static APIGatewayProxyRequestEvent post(String ruta, String cuerpo) {
        return new APIGatewayProxyRequestEvent().withHttpMethod("POST").withPath(ruta).withBody(cuerpo);
    }

    public static APIGatewayProxyRequestEvent put(String ruta, String cuerpo) {
        return new APIGatewayProxyRequestEvent().withHttpMethod("PUT").withPath(ruta).withBody(cuerpo);
    }

    public static APIGatewayProxyRequestEvent delete(String ruta) {
        return new APIGatewayProxyRequestEvent().withHttpMethod("DELETE").withPath(ruta);
    }

    public static APIGatewayProxyRequestEvent metodo(String metodo, String ruta) {
        return new APIGatewayProxyRequestEvent().withHttpMethod(metodo).withPath(ruta);
    }

    public static String examen(String sede, String grado, String curso, String fecha, String hora, int duracion) {
        return """
                {"sedeId":"%s","gradoId":"%s","cursoId":"%s","fecha":"%s","horaInicio":"%s","duracionMinutos":%d}
                """.formatted(sede, grado, curso, fecha, hora, duracion);
    }
}
