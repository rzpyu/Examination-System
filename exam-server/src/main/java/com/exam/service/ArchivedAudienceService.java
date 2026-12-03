package com.exam.service;

import com.exam.common.BizException;
import com.exam.entity.Student;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.util.*;

/** Freeze roster identity before releasing live class/student foreign keys. Caller locks exam row. */
@Service @RequiredArgsConstructor
public class ArchivedAudienceService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final ExamAudienceService audience;
    public void release(Long id) {
        if(jdbc.queryForObject("SELECT COUNT(*) FROM exam_audience_archive WHERE exam_id=?",Long.class,id)>0)return;
        Map<String,Object> snapshot=new LinkedHashMap<>();
        snapshot.put("classes",jdbc.queryForList("SELECT c.id,c.class_name FROM exam_class ec JOIN school_class c ON c.id=ec.class_id WHERE ec.exam_id=? ORDER BY c.id",id));
        snapshot.put("legacyStudentIds",jdbc.queryForList("SELECT student_id FROM exam_student WHERE exam_id=? ORDER BY student_id",Long.class,id));
        snapshot.put("students",jdbc.query("SELECT s.* FROM student s WHERE EXISTS(SELECT 1 FROM exam_class ec WHERE ec.exam_id=? AND ec.class_id=s.class_id) OR EXISTS(SELECT 1 FROM exam_student es WHERE es.exam_id=? AND es.student_id=s.id) OR EXISTS(SELECT 1 FROM exam_record r WHERE r.exam_id=? AND r.student_id=s.id) ORDER BY s.id",new org.springframework.jdbc.core.BeanPropertyRowMapper<>(Student.class),id,id,id));
        try {jdbc.update("INSERT INTO exam_audience_archive(exam_id,audience_json) VALUES (?,?)",id,json.writeValueAsString(snapshot));}
        catch(Exception e){throw new IllegalStateException("Cannot snapshot roster",e);}
        jdbc.update("DELETE FROM exam_class WHERE exam_id=?",id);
        jdbc.update("DELETE FROM exam_student WHERE exam_id=?",id);
    }
    public void restore(Long id) {
        List<String> rows=jdbc.queryForList("SELECT audience_json FROM exam_audience_archive WHERE exam_id=?",String.class,id);
        if(rows.isEmpty())return;
        try {
            Map<String,Object> data=json.readValue(rows.get(0),new TypeReference<Map<String,Object>>(){});
            for(Object v:(List<?>)data.get("classes")) {
                long cid=((Number)((Map<?,?>)v).get("id")).longValue();
                if(jdbc.queryForObject("SELECT COUNT(*) FROM school_class WHERE id=? AND status=1",Long.class,cid)==0)throw new BizException(409,"原班级已删除或停用，不能恢复该考试；请新建考试并重新选择班级");
                jdbc.update("INSERT INTO exam_class(exam_id,class_id) VALUES (?,?)",id,cid);
            }
            for(Object v:(List<?>)data.get("legacyStudentIds")) {
                long sid=((Number)v).longValue();
                if(jdbc.queryForObject("SELECT COUNT(*) FROM student WHERE id=?",Long.class,sid)==0)throw new BizException(409,"原考生已删除，请新建考试重新分配考生");
                jdbc.update("INSERT INTO exam_student(exam_id,student_id) VALUES (?,?)",id,sid);
            }
            jdbc.update("DELETE FROM exam_audience_archive WHERE exam_id=?",id);
        }catch(BizException e){throw e;}catch(Exception e){throw new IllegalStateException(e);}
    }
}
