package com.exam.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.exam.common.BizException;
import com.exam.entity.*;
import com.exam.mapper.*;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class SchoolClassService {
    private final SchoolClassMapper classes;
    private final StudentMapper students;
    private final ExamClassMapper examClasses;
    private final ClassOwnershipService ownership;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;

    public SchoolClass requireActive(Long id) {
        SchoolClass c = id == null ? null : classes.selectById(id);
        if (c == null || !Integer.valueOf(1).equals(c.getStatus())) throw new BizException("请选择已启用的班级");
        return c;
    }

    public SchoolClass byName(String name) {
        SchoolClass c = !StringUtils.hasText(name) ? null : classes.selectOne(new LambdaQueryWrapper<SchoolClass>().eq(SchoolClass::getClassName, name.trim()));
        return requireActive(c == null ? null : c.getId());
    }

    public List<SchoolClass> options() {
        return classes.selectList(new LambdaQueryWrapper<SchoolClass>().eq(SchoolClass::getStatus, 1).orderByAsc(SchoolClass::getClassName));
    }

    public List<ClassVO> list() {
        return jdbc.queryForList("SELECT c.*,u.real_name manager_name,(SELECT COUNT(*) FROM student s WHERE s.class_id=c.id) student_count FROM school_class c LEFT JOIN sys_user u ON u.id=c.managed_by ORDER BY c.class_name").stream().map(row->{
            ClassVO vo=new ClassVO();vo.setId(((Number)row.get("id")).longValue());vo.setClassName(String.valueOf(row.get("class_name")));vo.setStatus(((Number)row.get("status")).intValue());
            vo.setManagedBy(row.get("managed_by")==null?null:((Number)row.get("managed_by")).longValue());vo.setManagerName(row.get("manager_name")==null?"未分配":String.valueOf(row.get("manager_name")));vo.setStudentCount(((Number)row.get("student_count")).longValue());
            vo.setManageable(com.exam.security.SecurityUtils.isAdmin()||Objects.equals(vo.getManagedBy(),com.exam.security.SecurityUtils.requireUser().getUserId()));return vo;
        }).collect(Collectors.toList());
    }

    @Transactional
    public Long save(SchoolClass req) {
        if (!StringUtils.hasText(req.getClassName()) || req.getClassName().trim().length() > 100) throw new BizException("班级名称须为1至100字");
        String name = req.getClassName().trim();
        int status = req.getStatus() == null ? 1 : req.getStatus();
        if (status != 0 && status != 1) throw new BizException("班级状态无效");
        if (classes.selectCount(new LambdaQueryWrapper<SchoolClass>().eq(SchoolClass::getClassName, name).ne(req.getId()!=null, SchoolClass::getId, req.getId())) > 0) throw new BizException("班级名称已存在");
        SchoolClass c = req.getId() == null ? new SchoolClass() : classes.selectById(req.getId());
        if (c == null) throw new BizException("班级不存在");
        if (req.getId()!=null && status==0 && (students.selectCount(new LambdaQueryWrapper<Student>().eq(Student::getClassId,c.getId()))>0 || examClasses.selectCount(new LambdaQueryWrapper<ExamClass>().eq(ExamClass::getClassId,c.getId()))>0)) throw new BizException("班级仍有关联学生或考试，不能停用");
        if(req.getId()!=null)ownership.requireClass(req.getId());
        if(com.exam.security.SecurityUtils.isAdmin()) {
            if(req.getManagedBy()!=null && jdbc.queryForObject("SELECT COUNT(*) FROM sys_user WHERE id=? AND status=1 AND role IN ('ADMIN','TEACHER')",Long.class,req.getManagedBy())==0)throw new BizException("负责人须为启用的教师或管理员");
            c.setManagedBy(req.getManagedBy());
        } else if(req.getId()==null)c.setManagedBy(com.exam.security.SecurityUtils.requireUser().getUserId());
        c.setClassName(name); c.setStatus(status);
        if (c.getId()==null) { c.setCreatedAt(LocalDateTime.now()); classes.insert(c); }
        else {
            classes.updateById(c);
            students.update(null,new LambdaUpdateWrapper<Student>().eq(Student::getClassId,c.getId()).set(Student::getClassName,name));
        }
        return c.getId();
    }

    public static void validatePhone(String phone) {
        if (phone == null || !phone.matches("1[3-9][0-9]{9}")) throw new BizException("请输入有效的11位手机号");
    }

    @Data public static class ClassVO {
        private Long id; private String className; private Integer status; private Long studentCount; private Long managedBy; private String managerName; private boolean manageable;
    }
}
