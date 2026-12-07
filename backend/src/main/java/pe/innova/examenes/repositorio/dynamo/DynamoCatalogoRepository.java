package pe.innova.examenes.repositorio.dynamo;

import pe.innova.examenes.modelo.Catalogo;
import pe.innova.examenes.modelo.TipoCatalogo;
import pe.innova.examenes.repositorio.CatalogoRepository;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.GetItemResponse;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;

import java.util.List;
import java.util.Map;
import java.util.Optional;

public class DynamoCatalogoRepository implements CatalogoRepository {

    private final DynamoDbClient dynamo;
    private final String tabla;

    public DynamoCatalogoRepository(DynamoDbClient dynamo, String tabla) {
        this.dynamo = dynamo;
        this.tabla = tabla;
    }

    @Override
    public Optional<Catalogo> buscar(TipoCatalogo tipo, String id) {
        GetItemResponse respuesta = dynamo.getItem(b -> b
                .tableName(tabla)
                .key(Map.of(
                        "tipo", AttributeValue.fromS(tipo.name()),
                        "id", AttributeValue.fromS(id))));
        return respuesta.hasItem() ? Optional.of(aCatalogo(respuesta.item())) : Optional.empty();
    }

    @Override
    public List<Catalogo> listar(TipoCatalogo tipo) {
        QueryRequest consulta = QueryRequest.builder()
                .tableName(tabla)
                .keyConditionExpression("#tipo = :tipo")
                .expressionAttributeNames(Map.of("#tipo", "tipo"))
                .expressionAttributeValues(Map.of(":tipo", AttributeValue.fromS(tipo.name())))
                .build();
        return dynamo.queryPaginator(consulta).items().stream()
                .map(DynamoCatalogoRepository::aCatalogo)
                .toList();
    }

    private static Catalogo aCatalogo(Map<String, AttributeValue> item) {
        return new Catalogo(item.get("id").s(), item.get("nombre").s());
    }
}
