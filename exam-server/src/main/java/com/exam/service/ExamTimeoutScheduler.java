package com.exam.service;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.exam.entity.ExamRecord;
import com.exam.mapper.ExamRecordMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.time.LocalDateTime;

/** No browser connection is required. Each candidate is finalized in its own transaction. */
@Component @RequiredArgsConstructor @Slf4j
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="exam.scheduler.enabled", havingValue="true", matchIfMissing=true)
public class ExamTimeoutScheduler {
    private final ExamRecordMapper records;
    private final StudentExamService service;
    @Scheduled(fixedDelayString="${exam.timeout-scan-ms:3000}")
    public void scan() {
        for(ExamRecord r: records.selectList(new LambdaQueryWrapper<ExamRecord>()
                .eq(ExamRecord::getRecordStatus,"ANSWERING")
                .and(w->w.le(ExamRecord::getDeadline,LocalDateTime.now()).or().isNull(ExamRecord::getDeadline))
                .orderByAsc(ExamRecord::getId).last("LIMIT 500"))) {
            try { service.expireRecord(r.getId()); }
            catch(RuntimeException e) { log.error("Auto submission failed for record {}",r.getId(),e); }
        }
    }
}
