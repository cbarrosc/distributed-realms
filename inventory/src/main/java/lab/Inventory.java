package lab;

import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.web.bind.annotation.*;
import static lab.Event.Kind.*;

@SpringBootApplication
@RestController
public class Inventory extends Participant {
    public static void main(String[] args) {
        var app = new SpringApplication(Inventory.class);
        app.setDefaultProperties(Map.of("server.port", "8082", "server.address", "127.0.0.1"));
        app.run(args);
    }

    public Inventory(Bus bus) {
        super(bus, DeliverItem);
    }

    @GetMapping("/heroes/{id}")
    public Map<String, Integer> inspect(@PathVariable String id) {
        return Map.of("potion", store.count(id));
    }
}
