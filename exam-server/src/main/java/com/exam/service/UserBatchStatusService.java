package com.exam.service;

import com.exam.common.BizException;
import com.exam.dto.UserBatchStatusRequest;
import com.exam.security.LoginUser;
import com.exam.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Map;

/** One transaction for account/profile states and audit; keep exam history intact. */
@Service
@RequiredArgsConstructor
public class UserBatchStatusService {
    private final JdbcTemplate jdbc;
    private final OperLogService operLogService;
    private final AccountRetirementService retirement;
    private final ClassOwnershipService ownership;

    @Value public static class StatusResult {
        int selectedCount;
        int changedCount;
        int unchangedCount;
    }

    @Transactional
    public StatusResult update(UserBatchStatusRequest request) {
        return updateInternal(request,false);
    }

    @Transactional
    public StatusResult updateStudents(UserBatchStatusRequest request) {
        List<Long> ids=request.checkedIds();
        java.util.ArrayList<Long> users=new java.util.ArrayList<>();
        for(Long id:ids) {
            ownership.requireStudent(id);
            List<Long> linked=jdbc.queryForList("SELECT s.user_id FROM student s JOIN sys_user u ON u.id=s.user_id WHERE s.id=? AND u.role='STUDENT'",Long.class,id);
            if(linked.size()!=1)throw new BizException("学生不存在或关联账号异常，本次未修改任何账号");
            users.add(linked.get(0));
        }
        UserBatchStatusRequest translated=new UserBatchStatusRequest();translated.setIds(users);translated.setStatus(request.getStatus());
        return updateInternal(translated,true);
    }

    private StatusResult updateInternal(UserBatchStatusRequest request,boolean studentOnly) {
        LoginUser actor = SecurityUtils.requireUser();
        if (!"ADMIN".equals(actor.getRole()) && !(studentOnly && "TEACHER".equals(actor.getRole()))) throw new BizException(403, "没有权限批量启停这些账号");
        List<Long> ids = request.checkedIds();
        int target = request.getStatus();
        // Same lock order as bulk account deletion; a stale administrator request must not execute.
        jdbc.queryForList("SELECT id FROM sys_user WHERE role='ADMIN' ORDER BY id FOR UPDATE");
        Integer active = jdbc.queryForObject("SELECT COUNT(*) FROM sys_user WHERE id=? AND role=? AND status=1", Integer.class, actor.getUserId(),actor.getRole());
        if (active == null || active == 0) throw new BizException(403, "管理员状态已变更，请重新登录");
        if (target == 0 && ids.contains(actor.getUserId())) throw new BizException("本次未修改任何账号：不能停用当前登录管理员");
        int changed = 0;
        for (Long id : ids) {
            retirement.requireNotRetired(id);
            List<Map<String,Object>> rows = jdbc.queryForList("SELECT id,status,role FROM sys_user WHERE id=? FOR UPDATE", id);
            if (rows.isEmpty()) throw new BizException("本次未修改任何账号：编号" + id + "不存在，请刷新列表");
            if(studentOnly && !"STUDENT".equals(rows.get(0).get("role")))throw new BizException("学生角色已变化，本次未修改任何账号");
            if (((Number)rows.get(0).get("status")).intValue() != target) changed++;
        }
        for (Long id : ids) {
            jdbc.update("UPDATE sys_user SET status=?,updated_at=CURRENT_TIMESTAMP WHERE id=? AND status<>?", target, id, target);
            jdbc.update("UPDATE student SET status=?,updated_at=CURRENT_TIMESTAMP WHERE user_id=? AND status<>?", target, id, target);
        }
        operLogService.logAs(
            actor.getUserId(), actor.getUsername(), target == 1 ? "批量启用账号" : "批量停用账号",
            "ids=" + ids + "; status=" + target + "; changed=" + changed + "; unchanged=" + (ids.size()-changed));
        return new StatusResult(ids.size(), changed, ids.size()-changed);
    }
}
