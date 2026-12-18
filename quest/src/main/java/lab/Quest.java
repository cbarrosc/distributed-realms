package lab;

import software.amazon.awssdk.services.dynamodb.model.TransactionCanceledException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.web.bind.annotation.*;
import static lab.Event.Kind.*;

@SpringBootApplication
@RestController
public class Quest implements AutoCloseable {
    public static void main(String[] args) {
        var app = new SpringApplication(Quest.class);
        app.setDefaultProperties(Map.of("server.port", "8080", "server.address", "127.0.0.1"));
        app.run(args);
    }

    private final Store store = new Store("realms-quest");
    private final Bus bus;

    public Quest(Bus bus) {
        this.bus = bus;
        bus.listen(Bus.QUEST, this::handle);
    }

    record Reward(String rewardId, String state, Event.Payload payload) {}

    @GetMapping("/rewards/{id}")
    public Reward find(@PathVariable String id) {
        var row = store.get(id);
        if (row.isEmpty() || !row.containsKey("phase"))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return new Reward(id, row.get("phase").s(), Store.body(row).payload());
    }

    @PostMapping("/rewards/{id}")
    public Reward start(@PathVariable String id, @RequestBody Event.Payload payload) {
        try { Event.checkId(id); }
        catch (IllegalArgumentException invalid) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST); }
        var e = Event.create(GrantExperience, id, null, payload);
        try {
            store.commit(e, store.saga(e, "XP_PENDING", 0, null),
                    store.insert("grant#" + id, e));
        } catch (TransactionCanceledException failure) {
            if (store.get(id).isEmpty()) throw failure;
            var existing = find(id);
            if (!existing.payload().equals(payload)) throw new Conflict(e);
            return existing;
        }
        bus.publish(e);
        return new Reward(id, "XP_PENDING", payload);
    }

    private void handle(Event e) {
        if (e.type() != ExperienceGranted && e.type() != ItemDelivered)
            throw new IllegalArgumentException("wrong result");
        boolean xp = e.type() == ExperienceGranted;
        var row = store.get(e.rewardId());
        if (row.isEmpty() || !Store.body(row).payload().equals(e.payload())) throw new Conflict(e);
        store.checkMessage(e);
        var command = store.get((xp ? "grant#" : "deliver#") + e.rewardId());
        if (command.isEmpty() || !Store.body(command).messageId().equals(e.causationId()))
            throw new Conflict(e);
        String expected = xp ? "XP_PENDING" : "ITEM_PENDING";
        if (!expected.equals(row.get("phase").s())) {
            if (!xp && row.get("phase").s().equals("XP_PENDING")) throw new Conflict(e);
            Bus.trace("DUPLICATE", e);
            return;
        }
        if (xp) {
            var next = e.next(DeliverItem);
            store.commit(e, store.saga(next, "ITEM_PENDING", 1, expected),
                    store.insert("deliver#" + e.rewardId(), next));
            bus.publish(next);
        } else {
            store.commit(e, store.saga(e, "COMPLETED", 2, expected));
        }
    }

    public void close() { store.close(); }
}
