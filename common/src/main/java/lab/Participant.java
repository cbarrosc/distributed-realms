package lab;

import software.amazon.awssdk.services.dynamodb.model.TransactionCanceledException;
import static lab.Event.Kind.*;
import static lab.Bus.*;

abstract class Participant implements AutoCloseable {
    final Store store;
    private final Bus bus;
    private final Event.Kind command;

    Participant(Bus bus, Event.Kind command) {
        this.bus = bus;
        this.command = command;
        store = new Store(command == GrantExperience ? "realms-hero" : "realms-inventory");
        bus.listen(command == GrantExperience ? HERO : INVENTORY, this::handle);
    }

    private void handle(Event e) {
        if (e.type() != command) throw new IllegalArgumentException("wrong command");
        boolean xp = command == GrantExperience;
        var result = e.next(xp ? ExperienceGranted : ItemDelivered);
        try {
            store.commit(e, store.insert(e.rewardId(), result),
                    store.increment("hero#" + e.payload().heroId(), xp ? e.payload().xp() : 1));
        } catch (TransactionCanceledException failure) {
            store.checkMessage(e);
            var row = store.get(e.rewardId());
            if (row.isEmpty()) throw failure;
            if (!Store.body(row).payload().equals(e.payload())) throw new Conflict(e);
            trace("DUPLICATE", e);
            return; // Deliberately suppress the result on redelivery in lab 01.
        }
        if (xp && e.rewardId().equals(System.getenv("PAUSE_REWARD"))) {
            trace("BUSINESS_COMMITTED_BEFORE_RESULT_PUBLICATION", e);
            try { new java.util.concurrent.CountDownLatch(1).await(); }
            catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(stopped);
            }
        }
        bus.publish(result);
    }

    public void close() { store.close(); }
}
