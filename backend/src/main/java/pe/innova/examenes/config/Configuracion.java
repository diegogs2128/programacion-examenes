package pe.innova.examenes.config;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClientBuilder;

import java.net.URI;
import java.time.ZoneId;

public final class Configuracion {

    private Configuracion() {
    }

    public static DynamoDbClient clienteDynamo() {
        return clienteDynamo(variable("DYNAMODB_ENDPOINT", ""));
    }

    public static DynamoDbClient clienteDynamo(String endpoint) {
        DynamoDbClientBuilder cliente = DynamoDbClient.builder()
                .httpClient(UrlConnectionHttpClient.create())
                .region(Region.of(variable("AWS_REGION", "us-east-1")));
        if (!endpoint.isBlank()) {
            cliente.endpointOverride(URI.create(endpoint))
                    .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("local", "local")));
        }
        return cliente.build();
    }

    public static String tablaExamenes() {
        return variable("TABLA_EXAMENES", "Examenes");
    }

    public static String tablaAgenda() {
        return variable("TABLA_AGENDA", "ExamenesAgenda");
    }

    public static String tablaCatalogos() {
        return variable("TABLA_CATALOGOS", "Catalogos");
    }

    public static ZoneId zonaHoraria() {
        return ZoneId.of(variable("ZONA_HORARIA", "America/Lima"));
    }

    private static String variable(String nombre, String porDefecto) {
        String valor = System.getenv(nombre);
        return valor == null || valor.isBlank() ? porDefecto : valor.trim();
    }
}
