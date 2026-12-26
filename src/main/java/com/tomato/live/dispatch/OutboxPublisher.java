package com.tomato.live.dispatch;

import com.tomato.live.entity.OutboxEvent;
import com.tomato.live.repository.OutboxEventRepository;
import java.time.Clock;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** At-least-once delivery from the outbox table to Kafka. */
@Component
public class OutboxPublisher {
    private final OutboxEventRepository outbox;
    private final KafkaTemplate<Object, Object> kafka;
    private final Clock clock;
    private final String topic;

    public OutboxPublisher(OutboxEventRepository outbox, KafkaTemplate<Object, Object> kafka, Clock clock,
                           @Value("${app.dispatch.topic}") String topic) {
        this.outbox = outbox;
        this.kafka = kafka;
        this.clock = clock;
        this.topic = topic;
    }

    @Scheduled(fixedDelay = 500)
    @Transactional
    public void publish() {
        for (OutboxEvent e : outbox.lockPending()) {
            try {
                kafka.send(topic, e.orderId.toString(), e.orderId.toString()).get(5, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(ex);
            } catch (ExecutionException | TimeoutException ex) {
                throw new IllegalStateException("Kafka publish failed", ex);
            }
            e.publishedAt = clock.instant();
        }
    }
}
