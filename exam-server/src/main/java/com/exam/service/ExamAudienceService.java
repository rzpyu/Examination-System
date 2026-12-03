package com.exam.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.exam.entity.*;
import com.exam.mapper.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.util.*;
import java.util.stream.Collectors;

/** 班级考试动态读取当前成员；旧考试的个人名单仅用于兼容，已开考答卷始终保留。 */
@Service
@RequiredArgsConstructor
public class ExamAudienceService {
    private final ExamClassMapper classes;
    private final ExamStudentMapper legacy;
    private final StudentMapper students;
    private final SysUserMapper users;
    private final ExamRecordMapper records;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    private final com.fasterxml.jackson.databind.ObjectMapper json;
    public Map<String,Object> snapshot(Long examId) {
        List<String> rows=jdbc.queryForList("SELECT audience_json FROM exam_audience_archive WHERE exam_id=?",String.class,examId);
        if(rows.isEmpty())return null;
        try{return json.readValue(rows.get(0),new com.fasterxml.jackson.core.type.TypeReference<Map<String,Object>>(){});}
        catch(Exception e){throw new IllegalStateException(e);}
    }
    public List<String> classNames(Long id) {
        Map<String,Object> old=snapshot(id);
        if(old!=null)return ((List<?>)old.get("classes")).stream().map(c->String.valueOf(((Map<?,?>)c).get("class_name"))).collect(Collectors.toList());
        return jdbc.queryForList("SELECT c.class_name FROM exam_class ec JOIN school_class c ON c.id=ec.class_id WHERE ec.exam_id=? ORDER BY c.id",String.class,id);
    }


    public List<Long> classIds(Long examId) {
        return classes.selectList(new LambdaQueryWrapper<ExamClass>().eq(ExamClass::getExamId,examId)).stream().map(ExamClass::getClassId).collect(Collectors.toList());
    }

    public boolean eligible(Long examId, Student student) {
        if (!active(student)) return false;
        List<Long> ids=classIds(examId);
        if (!ids.isEmpty()) return ids.contains(student.getClassId());
        return legacy.selectCount(new LambdaQueryWrapper<ExamStudent>().eq(ExamStudent::getExamId,examId).eq(ExamStudent::getStudentId,student.getId()))>0;
    }

    private boolean active(Student s) {
        if (s==null || !Integer.valueOf(1).equals(s.getStatus())) return false;
        SysUser u=users.selectById(s.getUserId());
        return u!=null && Integer.valueOf(1).equals(u.getStatus()) && "STUDENT".equals(u.getRole());
    }

    public List<Student> participants(Long examId) {
        Map<String,Object> old=snapshot(examId);
        if(old!=null)return ((List<?>)old.get("students")).stream().map(s->json.convertValue(s,Student.class)).collect(Collectors.toList());
        List<Long> ids=classIds(examId);
        List<Student> selected;
        if (!ids.isEmpty()) selected=students.selectList(new LambdaQueryWrapper<Student>().in(Student::getClassId,ids));
        else {
            List<Long> legacyIds=legacy.selectList(new LambdaQueryWrapper<ExamStudent>().eq(ExamStudent::getExamId,examId)).stream().map(ExamStudent::getStudentId).collect(Collectors.toList());
            selected=legacyIds.isEmpty()?new ArrayList<>():students.selectBatchIds(legacyIds);
        }
        Map<Long,Student> result=new LinkedHashMap<>();
        Set<Long> activeUsers=new HashSet<>();
        List<Long> userIds=selected.stream().map(Student::getUserId).distinct().collect(Collectors.toList());
        if(!userIds.isEmpty())users.selectBatchIds(userIds).stream().filter(u->Integer.valueOf(1).equals(u.getStatus())&&"STUDENT".equals(u.getRole())).forEach(u->activeUsers.add(u.getId()));
        selected.stream().filter(s->Integer.valueOf(1).equals(s.getStatus())&&activeUsers.contains(s.getUserId())).forEach(s->result.put(s.getId(),s));
        List<Long> started=records.selectList(new LambdaQueryWrapper<ExamRecord>().eq(ExamRecord::getExamId,examId)).stream().map(ExamRecord::getStudentId).filter(sid->!result.containsKey(sid)).distinct().collect(Collectors.toList());
        if(!started.isEmpty())students.selectBatchIds(started).forEach(s->result.put(s.getId(),s));
        return new ArrayList<>(result.values());
    }
}
