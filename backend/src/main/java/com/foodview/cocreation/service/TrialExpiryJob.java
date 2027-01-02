package com.foodview.cocreation.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
@ConditionalOnProperty(name = "foodview.trials.schedule", matchIfMissing = true)
@RequiredArgsConstructor
@Slf4j
public class TrialExpiryJob {
    private final TrialService trials;

    @Scheduled(fixedDelayString = "${foodview.trials.delay-ms:60000}")
    public void sweep() {
        for (var id : trials.due()) {
            try {
                trials.expire(id);
            } catch (RuntimeException ex) {
                log.error("试供 {} 到期处理失败，下轮重试", id, ex);
            }
        }
    }
}
