package lab;

import java.net.URI;
import java.util.Map;
import java.util.function.Consumer;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.auth.credentials.*;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.*;
import tools.jackson.databind.json.JsonMapper;
import static software.amazon.awssdk.services.sqs.model.QueueAttributeName.*;

@Component
public class Bus implements AutoCloseable {
    static final URI LOCAL = URI.create("http://127.0.0.1:4566");
    static final StaticCredentialsProvider AUTH = StaticCredentialsProvider.create(
            AwsBasicCredentials.create("test", "test"));
    static final JsonMapper JSON = JsonMapper.builder().build();
    static final String HERO = "hero-commands", INVENTORY = "inventory-commands", QUEST = "quest-results";
    private static final org.slf4j.Logger log = LoggerFactory.getLogger(Bus.class);
    private final SqsClient sqs = SqsClient.builder().endpointOverride(LOCAL)
            .region(Region.US_EAST_1).credentialsProvider(AUTH).build();
    private Thread worker;

    private String ensureQueue(String name) {
        try {
            return sqs.getQueueUrl(q -> q.queueName(name)).queueUrl();
        } catch (QueueDoesNotExistException missing) {
            return sqs.createQueue(q -> q.queueName(name)).queueUrl();
        }
    }

    private String provision(String name) {
        var dlq = ensureQueue(name + "-dlq");
        var arn = sqs.getQueueAttributes(q -> q.queueUrl(dlq).attributeNames(QUEUE_ARN))
                .attributes().get(QUEUE_ARN);
        var policy = JSON.writeValueAsString(Map.of("deadLetterTargetArn", arn, "maxReceiveCount", 5));
        var url = ensureQueue(name);
        sqs.setQueueAttributes(q -> q.queueUrl(url).attributes(
                Map.of(VISIBILITY_TIMEOUT, "5", REDRIVE_POLICY, policy)));
        return url;
    }

    static void trace(String action, Event e) {
        log.info("{} type={} rewardId={} messageId={}", action, e.type(), e.rewardId(), e.messageId());
    }

    void publish(Event e) {
        String name = switch (e.type()) {
            case GrantExperience -> HERO;
            case DeliverItem -> INVENTORY;
            default -> QUEST;
        };
        String url = sqs.getQueueUrl(q -> q.queueName(name)).queueUrl();
        sqs.sendMessage(q -> q.queueUrl(url).messageBody(JSON.writeValueAsString(e)));
        trace("PUBLISHED", e);
    }

    void listen(String queue, Consumer<Event> handle) {
        if (QUEST.equals(queue)) {
            provision(HERO);
            provision(INVENTORY);
        }
        String url = provision(queue);
        worker = Thread.startVirtualThread(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    for (var m : sqs.receiveMessage(q -> q.queueUrl(url).waitTimeSeconds(2)
                            .messageSystemAttributeNames(MessageSystemAttributeName.APPROXIMATE_RECEIVE_COUNT)).messages()) {
                        Event e = JSON.readValue(m.body(), Event.class);
                        if (e == null) throw new IllegalArgumentException("null event");
                        trace("RECEIVED " + m.attributes(), e);
                        handle.accept(e);
                        sqs.deleteMessage(q -> q.queueUrl(url).receiptHandle(m.receiptHandle()));
                        trace("ACK", e);
                    }
                } catch (IllegalArgumentException | tools.jackson.core.JacksonException malformed) {
                    log.warn("INVALID_MESSAGE", malformed);
                } catch (Conflict conflict) {
                    log.warn("BUSINESS_CONFLICT {}", conflict.getMessage());
                } catch (RuntimeException failure) {
                    if (Thread.currentThread().isInterrupted()) return;
                    log.error("TECHNICAL_FAILURE", failure);
                    try { Thread.sleep(500); }
                    catch (InterruptedException stopped) { return; }
                }
            }
        });
    }

    public void close() {
        if (worker != null) worker.interrupt();
        sqs.close();
    }
}
