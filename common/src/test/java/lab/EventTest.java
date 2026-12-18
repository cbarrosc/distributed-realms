package lab;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static lab.Event.Kind.*;

class EventTest {
    private final Event.Payload payload = new Event.Payload("ada", 100, "potion");

    @Test void preservesCorrelationAcrossSerialization() {
        var command = Event.create(GrantExperience, "r1", null, payload);
        var result = command.next(ExperienceGranted);
        assertEquals(command.messageId(), result.causationId());
        assertNotEquals(command.messageId(), result.messageId());
        assertEquals("r1", result.rewardId());
        assertEquals(result, Bus.JSON.readValue(Bus.JSON.writeValueAsString(result), Event.class));
    }

    @Test void rejectsInvalidContracts() {
        assertThrows(IllegalArgumentException.class, () -> new Event.Payload("ada", -1, "potion"));
        assertThrows(IllegalArgumentException.class, () -> Event.create(DeliverItem, "r1", null, payload));
        assertThrows(IllegalArgumentException.class, () -> Event.create(GrantExperience, "a#b", null, payload));
    }
}
