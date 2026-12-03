package com.exam.service;

import com.exam.mapper.ExamEventMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** The server counts a reported leave even when the browser suspends its timers. */
@Component @RequiredArgsConstructor @Slf4j
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="exam.scheduler.enabled", havingValue="true", matchIfMissing=true)
public class ScreenAwayScheduler {
    private final ExamEventMapper events;
    private final StudentExamService service;
    @Scheduled(fixedDelayString="${exam.away-scan-ms:500}")
    public void scan() {
        for (Long id:events.dueAwayRecords()) {
            try { service.settleAwayRecord(id); }
            catch (RuntimeException e) { log.error("Away event processing failed for record {}",id,e); }
        }
    }
}
