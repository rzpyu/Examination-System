package com.exam.service;

import com.exam.common.BizException;
import com.exam.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.util.*;

/** Explicit manager ownership; legacy unassigned classes require administrator assignment. */
@Service @RequiredArgsConstructor
public class ClassOwnershipService {
    private final JdbcTemplate jdbc;
    public boolean canManageClass(Long id) {
        if(SecurityUtils.isAdmin())return true;
        return id!=null && jdbc.queryForObject("SELECT COUNT(*) FROM school_class WHERE id=? AND managed_by=?",Long.class,id,SecurityUtils.requireUser().getUserId())>0;
    }
    public void requireClass(Long id) {
        if(!canManageClass(id))throw new BizException(403,"仅可管理自己负责的班级；未分配负责人请联系管理员");
    }
    public void requireStudent(Long id) {
        if(SecurityUtils.isAdmin())return;
        List<Long> ids=jdbc.queryForList("SELECT class_id FROM student WHERE id=?",Long.class,id);
        if(ids.isEmpty())throw new BizException(404,"学生不存在");
        requireClass(ids.get(0));
    }
    /** Authorize the complete selection before reading labels or dependency counts. */
    public void requireDeletionScope(String type,List<Long> ids,boolean lock) {
        if(SecurityUtils.isAdmin())return;
        if(!"TEACHER".equals(SecurityUtils.requireUser().getRole()) || !Arrays.asList("classes","students").contains(type))throw new BizException(403,"没有权限");
        String marks=String.join(",",Collections.nCopies(ids.size(),"?"));
        List<Object> params=new ArrayList<>(ids);params.add(SecurityUtils.requireUser().getUserId());
        String sql="classes".equals(type)?"SELECT id FROM school_class WHERE id IN ("+marks+") AND managed_by=? ORDER BY id":"SELECT s.id FROM student s JOIN school_class c ON c.id=s.class_id WHERE s.id IN ("+marks+") AND c.managed_by=? ORDER BY s.id";
        if(jdbc.queryForList(sql+(lock?" FOR UPDATE":""),Long.class,params.toArray()).size()!=ids.size())throw new BizException(403,"所选记录不在您的管理范围内，请重新选择");
    }
    public String deletionReason(String type,Long id) {
        if(SecurityUtils.isAdmin() || "users".equals(type))return null;
        if("classes".equals(type))return canManageClass(id)?null:"仅可删除自己负责的班级";
        List<Long> ids=jdbc.queryForList("SELECT class_id FROM student WHERE id=?",Long.class,id);
        return !ids.isEmpty()&&canManageClass(ids.get(0))?null:"仅可删除自己负责班级的学生";
    }
}
