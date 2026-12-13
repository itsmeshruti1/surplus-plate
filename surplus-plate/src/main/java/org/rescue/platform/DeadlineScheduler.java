package org.rescue.platform;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Configuration
@EnableScheduling
public class DeadlineScheduler {
    private final RescueService service;
    private static final Logger log=LoggerFactory.getLogger(DeadlineScheduler.class);
    public DeadlineScheduler(RescueService service) { this.service=service; }
    @Scheduled(fixedDelayString="${app.reminders.delay-ms}",initialDelay=60000)
    public void check() {
        for(long id:service.pendingRescueIds()) {
            try { service.processDeadline(id); }
            catch (RuntimeException e) { log.error("Deadline check failed for rescue {}",id,e); }
        }
    }
}
