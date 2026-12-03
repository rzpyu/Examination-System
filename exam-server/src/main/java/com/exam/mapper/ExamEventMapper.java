package com.exam.mapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.exam.entity.ExamEvent;
import org.apache.ibatis.annotations.Mapper;
@Mapper public interface ExamEventMapper extends BaseMapper<ExamEvent> {
    @org.apache.ibatis.annotations.Select("SELECT DISTINCT ev.record_id FROM exam_event ev JOIN exam_record r ON r.id=ev.record_id JOIN exam e ON e.id=r.exam_id WHERE ev.event_type='SCREEN_LEAVE' AND ev.counted=0 AND r.record_status='ANSWERING' AND e.anti_cheat_enabled=1 ORDER BY ev.record_id LIMIT 500")
    java.util.List<Long> dueAwayRecords();
}
