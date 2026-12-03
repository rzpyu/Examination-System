package com.exam.service;

import com.exam.common.BizException;
import com.exam.dto.BatchDeleteRequest;
import com.exam.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

/** Validate the entire selection before deleting; one rejected row cancels the whole batch. */
@Service
@RequiredArgsConstructor
public class BatchDeleteService {
    private final JdbcTemplate jdbc;
    private final OperLogService operLogService;
    private final ClassOwnershipService ownership;
    private final AccountRetirementService accounts;

    @Value public static class DeleteResult { int deletedCount; }

    @Transactional
    public DeleteResult delete(String type, BatchDeleteRequest request) {
        String role = SecurityUtils.requireUser().getRole();
        if (!("ADMIN".equals(role) || ("TEACHER".equals(role) && !"users".equals(type))))
            throw new BizException(403, "没有权限");
        List<Long> ids = request.checkedIds();
        if("users".equals(type)||"students".equals(type))return new DeleteResult(accounts.deletePreserving(type,ids));
        ownership.requireDeletionScope(type,ids,true);
        if(!"classes".equals(type))throw new BizException("删除类型无效");
        String table="school_class";
        List<String> blocked = new ArrayList<>();
        List<Map<String,Object>> rows = new ArrayList<>();
        // Consistent ID order reduces deadlocks between overlapping batches.
        for (Long id : ids) {
            List<Map<String,Object>> found=jdbc.queryForList("SELECT * FROM "+table+" WHERE id=? FOR UPDATE",id);
            if(found.isEmpty()) { blocked.add("编号"+id+"：记录已不存在，请刷新列表"); continue; }
            Map<String,Object> row=found.get(0); rows.add(row);
            String label=String.valueOf(row.get("classes".equals(type)?"class_name":"users".equals(type)?"username":"student_no"));
            String reason=ownership.deletionReason(type,id);
            if(reason==null)reason=classReason(id);
            if(reason!=null) blocked.add(label+"："+reason);
        }
        if(!blocked.isEmpty()) throw new BizException(409,"本次未删除任何记录。"+String.join("；",blocked.subList(0,Math.min(8,blocked.size())))+(blocked.size()>8?"；另有"+(blocked.size()-8)+"条受保护记录":""));
        for(Map<String,Object> row:rows) {
            long id=((Number)row.get("id")).longValue();
            if("classes".equals(type)) jdbc.update("DELETE FROM school_class WHERE id=?",id);

        }
        operLogService.logAs(
            SecurityUtils.requireUser().getUserId(),SecurityUtils.requireUser().getUsername(),"批量删除"+type,"ids="+ids+"; deleted="+ids.size());
        return new DeleteResult(ids.size());
    }

    private String classReason(long id) {
        if(count("student","class_id",id)>0) return "班级仍有学生档案（含已删除账号的保留档案），请先转班；删除账号不会清理班级关系";
        if(count("exam_class","class_id",id)>0) return "班级仍关联实时考试；请先归档对应考试并释放名单";
        return null;
    }
    private long count(String table,String field,long id) {
        Long n=jdbc.queryForObject("SELECT COUNT(*) FROM "+table+" WHERE "+field+"=?",Long.class,id);
        return n==null?0:n;
    }
}
