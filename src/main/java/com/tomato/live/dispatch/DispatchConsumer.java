package com.tomato.live.dispatch;

import com.tomato.live.service.DispatchService;
import java.util.UUID;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class DispatchConsumer {
    private final DispatchService dispatch;

    public DispatchConsumer(DispatchService dispatch) {
        this.dispatch = dispatch;
    }

    @KafkaListener(topics = "${app.dispatch.topic}", groupId = "dispatch")
    public void onReady(String orderId) {
        dispatch.dispatch(UUID.fromString(orderId));
    }
}
