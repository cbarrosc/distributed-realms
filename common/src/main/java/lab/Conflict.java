package lab;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.CONFLICT)
class Conflict extends RuntimeException {
    Conflict(Event e) {
        super("rewardId=" + e.rewardId() + " messageId=" + e.messageId());
    }
}
