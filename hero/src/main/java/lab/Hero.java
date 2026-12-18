package lab;

import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.web.bind.annotation.*;
import static lab.Event.Kind.*;

@SpringBootApplication
@RestController
public class Hero extends Participant {
    public static void main(String[] args) {
        var app = new SpringApplication(Hero.class);
        app.setDefaultProperties(Map.of("server.port", "8081", "server.address", "127.0.0.1"));
        app.run(args);
    }

    public Hero(Bus bus) {
        super(bus, GrantExperience);
    }

    @GetMapping("/heroes/{id}")
    public Map<String, Integer> inspect(@PathVariable String id) {
        return Map.of("xp", store.count(id));
    }
}
