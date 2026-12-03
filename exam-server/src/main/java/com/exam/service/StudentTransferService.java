package com.exam.service;

import com.exam.common.BizException;
import com.exam.dto.BatchDeleteRequest;
import com.exam.security.SecurityUtils;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Service @RequiredArgsConstructor
public class StudentTransferService {
    private final JdbcTemplate jdbc;
    private final OperLogService operLogService;
    private final ClassOwnershipService ownership;
    @Data public static class Request extends BatchDeleteRequest {private Long classId;}
    @Transactional public Map<String,Object> transfer(Request req) {
        String role=SecurityUtils.requireUser().getRole();
        if(!"ADMIN".equals(role)&&!"TEACHER".equals(role))throw new BizException(403,"没有权限");
        List<Long> ids=req.checkedIds();
        ownership.requireClass(req.getClassId());
        for(Long id:ids)ownership.requireStudent(id);
        List<Map<String,Object>> classes=jdbc.queryForList("SELECT * FROM school_class WHERE id=? AND status=1 FOR UPDATE",req.getClassId());
        if(classes.isEmpty())throw new BizException("请选择已启用的目标班级");
        for(Long id:ids)if(jdbc.queryForList("SELECT id FROM student WHERE id=? FOR UPDATE",id).isEmpty())throw new BizException("学生不存在，本次未转班任何学生");
        int changed=0;
        for(Long id:ids)changed+=jdbc.update("UPDATE student SET class_id=?,class_name=?,updated_at=CURRENT_TIMESTAMP WHERE id=? AND (class_id IS NULL OR class_id<>?)",req.getClassId(),classes.get(0).get("class_name"),id,req.getClassId());
        operLogService.logAs(SecurityUtils.requireUser().getUserId(),SecurityUtils.requireUser().getUsername(),"批量转班","students="+ids+"; targetClass="+req.getClassId()+"; changed="+changed);
        Map<String,Object> result=new LinkedHashMap<>();result.put("changedCount",changed);result.put("selectedCount",ids.size());return result;
    }
}
