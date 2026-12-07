package pe.innova.examenes.repositorio.dynamo;

import pe.innova.examenes.modelo.Agenda;
import pe.innova.examenes.modelo.Bloque;
import pe.innova.examenes.modelo.EstadoExamen;
import pe.innova.examenes.modelo.Examen;
import pe.innova.examenes.repositorio.ConcurrenciaException;
import pe.innova.examenes.repositorio.ExamenRepository;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.GetItemResponse;
import software.amazon.awssdk.services.dynamodb.model.Put;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItem;
import software.amazon.awssdk.services.dynamodb.model.TransactionCanceledException;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class DynamoExamenRepository implements ExamenRepository {

    public static final String INDICE_SEDE_FECHA = "sede-fecha-index";

    private final DynamoDbClient dynamo;
    private final String tablaExamenes;
    private final String tablaAgenda;

    public DynamoExamenRepository(DynamoDbClient dynamo, String tablaExamenes, String tablaAgenda) {
        this.dynamo = dynamo;
        this.tablaExamenes = tablaExamenes;
        this.tablaAgenda = tablaAgenda;
    }

    @Override
    public Optional<Examen> buscarPorId(String id) {
        GetItemResponse respuesta = dynamo.getItem(b -> b
                .tableName(tablaExamenes)
                .key(Map.of("id", texto(id)))
                .consistentRead(true));
        return respuesta.hasItem() ? Optional.of(aExamen(respuesta.item())) : Optional.empty();
    }

    @Override
    public List<Examen> listarPorSedeYFecha(String sedeId, LocalDate fecha) {
        QueryRequest consulta = QueryRequest.builder()
                .tableName(tablaExamenes)
                .indexName(INDICE_SEDE_FECHA)
                .keyConditionExpression("sedeId = :sede AND begins_with(fechaHora, :fecha)")
                .expressionAttributeValues(Map.of(
                        ":sede", texto(sedeId),
                        ":fecha", texto(fecha + "T")))
                .build();
        return dynamo.queryPaginator(consulta).items().stream()
                .map(DynamoExamenRepository::aExamen)
                .toList();
    }

    @Override
    public Agenda obtenerAgenda(String sedeId, String gradoId, LocalDate fecha) {
        GetItemResponse respuesta = dynamo.getItem(b -> b
                .tableName(tablaAgenda)
                .key(Map.of("agendaId", texto(Agenda.clave(sedeId, gradoId, fecha))))
                .consistentRead(true));
        if (!respuesta.hasItem()) {
            return Agenda.vacia(sedeId, gradoId, fecha);
        }
        Map<String, AttributeValue> item = respuesta.item();
        List<Bloque> bloques = item.get("bloques").m().entrySet().stream()
                .map(e -> new Bloque(e.getKey(), entero(e.getValue().m().get("inicio")), entero(e.getValue().m().get("fin"))))
                .sorted(Comparator.comparingInt(Bloque::inicio))
                .toList();
        return new Agenda(sedeId, gradoId, fecha, Long.parseLong(item.get("version").n()), bloques);
    }

    @Override
    public void guardar(Examen examen, List<Agenda> agendas) {
        List<TransactWriteItem> escrituras = new ArrayList<>();
        escrituras.add(TransactWriteItem.builder()
                .put(p -> p.tableName(tablaExamenes).item(aItem(examen)))
                .build());
        for (Agenda agenda : agendas) {
            escrituras.add(TransactWriteItem.builder().put(escrituraDe(agenda)).build());
        }
        try {
            dynamo.transactWriteItems(b -> b.transactItems(escrituras));
        } catch (TransactionCanceledException e) {
            boolean porConcurrencia = e.cancellationReasons().stream()
                    .anyMatch(r -> "ConditionalCheckFailed".equals(r.code()) || "TransactionConflict".equals(r.code()));
            if (porConcurrencia) {
                throw new ConcurrenciaException("La agenda cambió mientras se guardaba el examen " + examen.id(), e);
            }
            throw e;
        }
    }

    private Put escrituraDe(Agenda agenda) {
        Map<String, AttributeValue> bloques = new HashMap<>();
        for (Bloque bloque : agenda.bloques()) {
            bloques.put(bloque.examenId(), AttributeValue.fromM(Map.of(
                    "inicio", numero(bloque.inicio()),
                    "fin", numero(bloque.fin()))));
        }
        Map<String, AttributeValue> item = Map.of(
                "agendaId", texto(agenda.clave()),
                "sedeId", texto(agenda.sedeId()),
                "gradoId", texto(agenda.gradoId()),
                "fecha", texto(agenda.fecha().toString()),
                "version", numero(agenda.version() + 1),
                "bloques", AttributeValue.fromM(bloques));

        Put.Builder put = Put.builder().tableName(tablaAgenda).item(item);
        if (agenda.version() == 0) {
            put.conditionExpression("attribute_not_exists(agendaId)");
        } else {
            put.conditionExpression("#version = :leida")
                    .expressionAttributeNames(Map.of("#version", "version"))
                    .expressionAttributeValues(Map.of(":leida", numero(agenda.version())));
        }
        return put.build();
    }

    private static Map<String, AttributeValue> aItem(Examen examen) {
        Map<String, AttributeValue> item = new HashMap<>();
        item.put("id", texto(examen.id()));
        item.put("sedeId", texto(examen.sedeId()));
        item.put("gradoId", texto(examen.gradoId()));
        item.put("cursoId", texto(examen.cursoId()));
        item.put("fecha", texto(examen.fecha().toString()));
        item.put("horaInicio", texto(examen.horaInicio().toString()));
        item.put("duracionMinutos", numero(examen.duracionMinutos()));
        item.put("estado", texto(examen.estado().name()));
        item.put("creadoEn", texto(examen.creadoEn().toString()));
        item.put("actualizadoEn", texto(examen.actualizadoEn().toString()));
        item.put("fechaHora", texto(examen.fecha() + "T" + examen.horaInicio()));
        return item;
    }

    private static Examen aExamen(Map<String, AttributeValue> item) {
        return new Examen(
                item.get("id").s(),
                item.get("sedeId").s(),
                item.get("gradoId").s(),
                item.get("cursoId").s(),
                LocalDate.parse(item.get("fecha").s()),
                LocalTime.parse(item.get("horaInicio").s()),
                entero(item.get("duracionMinutos")),
                EstadoExamen.valueOf(item.get("estado").s()),
                Instant.parse(item.get("creadoEn").s()),
                Instant.parse(item.get("actualizadoEn").s()));
    }

    private static AttributeValue texto(String valor) {
        return AttributeValue.fromS(valor);
    }

    private static AttributeValue numero(long valor) {
        return AttributeValue.fromN(Long.toString(valor));
    }

    private static int entero(AttributeValue valor) {
        return Integer.parseInt(valor.n());
    }
}
