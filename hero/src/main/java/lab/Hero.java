package lab;

import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.web.bind.annotation.*;
import static lab.Event.Kind.*;

@SpringBootApplication
@RestController
public class Hero extends Participant {
    static void main(String[] args) {
        SpringApplication.run(Hero.class, args);
    }

    public Hero(Bus bus) {
        super(bus, GrantExperience);
    }

    @GetMapping("/heroes/{id}")
    public Map<String, Integer> inspect(@PathVariable String id) {
        return Map.of("xp", store.count(id));
    }
}
