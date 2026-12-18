package lab;

import java.time.Instant;
import java.util.UUID;

public record Event(String messageId, Kind type, int schemaVersion, String rewardId,
                    String causationId, Instant occurredAt, Payload payload) {
    public enum Kind { GrantExperience, ExperienceGranted, DeliverItem, ItemDelivered }

    public record Payload(String heroId, int xp, String item) {
        public Payload {
            checkId(heroId);
            if (xp != 100 || !"potion".equals(item)) throw new IllegalArgumentException("reward");
        }
    }

    static void checkId(String id) {
        if (id == null || !id.matches("[a-zA-Z0-9_-]{1,100}")) throw new IllegalArgumentException("id");
    }

    public Event {
        checkId(messageId);
        checkId(rewardId);
        if (type != Kind.GrantExperience || causationId != null) checkId(causationId);
        if (type == null || schemaVersion != 1 || occurredAt == null || payload == null)
            throw new IllegalArgumentException("contract");
    }

    public static Event create(Kind type, String reward, String cause, Payload payload) {
        return new Event(UUID.randomUUID().toString(), type, 1, reward, cause, Instant.now(), payload);
    }

    public Event next(Kind kind) {
        return create(kind, rewardId, messageId, payload);
    }
}
