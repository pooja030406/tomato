package com.tomato.live.dispatch;

import com.tomato.live.service.DispatchService;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Timeouts live in PostgreSQL, so they survive restarts. */
@Component
public class DispatchScheduler {
    private static final Logger log = LoggerFactory.getLogger(DispatchScheduler.class);
    private final DispatchService dispatch;

    public DispatchScheduler(DispatchService dispatch) {
        this.dispatch = dispatch;
    }

    @Scheduled(fixedDelay = 1000)
    public void expireOffers() {
        for (UUID id : dispatch.expiredOfferIds()) {
            try {
                dispatch.expire(id);
            } catch (RuntimeException e) {
                log.warn("Could not expire offer {}; will retry", id, e);
            }
        }
    }

    @Scheduled(fixedDelay = 2000)
    public void requeue() {
        dispatch.requeueDue();
    }
}
