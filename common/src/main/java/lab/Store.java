package lab;

import java.util.*;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.*;
import static software.amazon.awssdk.services.dynamodb.model.AttributeValue.*;
import static lab.Bus.*;

class Store implements AutoCloseable {
    private final String table;
    private final DynamoDbClient db = DynamoDbClient.builder().endpointOverride(LOCAL)
            .region(Region.US_EAST_1).credentialsProvider(AUTH).build();

    Store(String table) {
        this.table = table;
        try {
            db.createTable(t -> t.tableName(table).billingMode(BillingMode.PAY_PER_REQUEST)
                    .attributeDefinitions(AttributeDefinition.builder().attributeName("pk").attributeType(ScalarAttributeType.S).build())
                    .keySchema(KeySchemaElement.builder().attributeName("pk").keyType(KeyType.HASH).build()));
        } catch (ResourceInUseException exists) {
            // Restarts preserve the table.
        }
        db.waiter().waitUntilTableExists(t -> t.tableName(table)).matched().exception()
                .ifPresent(error -> { throw new IllegalStateException(error); });
    }

    private Map<String, AttributeValue> key(String id) {
        return Map.of("pk", fromS(id));
    }

    Map<String, AttributeValue> get(String id) {
        return db.getItem(r -> r.tableName(table).key(key(id)).consistentRead(true)).item();
    }

    TransactWriteItem insert(String id, Event e) {
        return TransactWriteItem.builder().put(p -> p.tableName(table)
                .item(Map.of("pk", fromS(id), "body", fromS(JSON.writeValueAsString(e))))
                .conditionExpression("attribute_not_exists(pk)")).build();
    }

    TransactWriteItem increment(String id, int amount) {
        return TransactWriteItem.builder().update(u -> u.tableName(table).key(key(id))
                .updateExpression("ADD totalAmount :n")
                .expressionAttributeValues(Map.of(":n", fromN(Integer.toString(amount))))).build();
    }

    int count(String hero) {
        return Integer.parseInt(get("hero#" + hero).getOrDefault("totalAmount", fromN("0")).n());
    }

    TransactWriteItem saga(Event e, String state, int version, String previous) {
        var put = Put.builder().tableName(table).item(Map.of("pk", fromS(e.rewardId()),
                "body", fromS(JSON.writeValueAsString(e)), "phase", fromS(state),
                "revision", fromN(Integer.toString(version))));
        if (previous == null) put.conditionExpression("attribute_not_exists(pk)");
        else put.conditionExpression("phase = :p AND revision = :v")
                .expressionAttributeValues(Map.of(":p", fromS(previous), ":v", fromN(Integer.toString(version - 1))));
        return TransactWriteItem.builder().put(put.build()).build();
    }

    static Event body(Map<String, AttributeValue> row) {
        return JSON.readValue(row.get("body").s(), Event.class);
    }

    void commit(Event e, TransactWriteItem... writes) {
        var items = new ArrayList<>(List.of(writes));
        items.add(insert("message#" + e.messageId(), e));
        db.transactWriteItems(t -> t.transactItems(items));
        trace("COMMIT", e);
    }

    void checkMessage(Event e) {
        var row = get("message#" + e.messageId());
        if (!row.isEmpty() && !body(row).equals(e)) throw new Conflict(e);
    }

    public void close() { db.close(); }
}
