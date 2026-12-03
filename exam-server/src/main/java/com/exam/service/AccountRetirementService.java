package com.exam.service;

import com.exam.common.BizException;
import com.exam.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Service @RequiredArgsConstructor
public class AccountRetirementService {
    private final JdbcTemplate jdbc;
    private final OperLogService operLogService;
    private final ClassOwnershipService ownership;
    public List<Map<String,Object>> targets() {
        if(!SecurityUtils.isAdmin())throw new BizException(403,"仅管理员可分配负责人或移交内容");
        return jdbc.queryForList("SELECT u.id,u.real_name,u.username,u.role FROM sys_user u LEFT JOIN account_retirement a ON a.user_id=u.id WHERE u.status=1 AND u.role IN ('ADMIN','TEACHER') AND a.user_id IS NULL ORDER BY u.real_name,u.id");
    }
    public void requireNotRetired(Long id) {
        if(id!=null&&jdbc.queryForObject("SELECT COUNT(*) FROM account_retirement WHERE user_id=?",Long.class,id)>0)throw new BizException(409,"账号已退役，请先通过退役恢复操作恢复身份");
    }
    /** Logical deletion keeps every content row, author, membership and historical identity. */
    @Transactional public int deletePreserving(String type,List<Long> ids) {
        boolean studentIds="students".equals(type);
        if(!studentIds&&!"users".equals(type))throw new BizException(400,"删除类型无效");
        if(!SecurityUtils.isAdmin()&&!studentIds)throw new BizException(403,"仅管理员可删除账号");
        Long actor=SecurityUtils.requireUser().getUserId();
        String role=SecurityUtils.requireUser().getRole();
        // Same lock ordering as administrator status changes; revalidate live permissions.
        jdbc.queryForList("SELECT id FROM sys_user WHERE role='ADMIN' ORDER BY id FOR UPDATE");
        ownership.requireDeletionScope(type,ids,true);
        if(jdbc.queryForObject("SELECT COUNT(*) FROM sys_user WHERE id=? AND role=? AND status=1",Long.class,actor,role)!=1L)throw new BizException(403,"账号状态已变化，请重新登录");
        SortedSet<Long> users=new TreeSet<>();
        for(Long id:ids){
            if(studentIds){
                List<Long> found=jdbc.queryForList("SELECT user_id FROM student WHERE id=? FOR UPDATE",Long.class,id);
                if(found.isEmpty())throw new BizException(409,"学生记录不存在，请刷新列表");
                users.add(found.get(0));
            }else users.add(id);
        }
        List<Map<String,Object>> targets=new ArrayList<>();
        for(Long id:users){
            if(actor.equals(id))throw new BizException(409,"不能删除当前登录账号");
            List<Map<String,Object>> rows=jdbc.queryForList("SELECT * FROM sys_user WHERE id=? FOR UPDATE",id);
            if(rows.isEmpty())throw new BizException(409,"账号不存在，请刷新列表");
            if(studentIds&&!"STUDENT".equals(rows.get(0).get("role")))throw new BizException(409,"学生档案关联账号异常，请联系管理员");
            requireNotRetired(id);
            jdbc.queryForList("SELECT id FROM student WHERE user_id=? FOR UPDATE",id);
            if(jdbc.queryForObject("SELECT COUNT(*) FROM exam_record r JOIN student s ON s.id=r.student_id WHERE s.user_id=? AND r.record_status='ANSWERING'",Long.class,id)>0)throw new BizException(409,"学生仍在考试，请先结束考试；答卷和成绩将保留");
            targets.add(rows.get(0));
        }
        // Validate the complete batch first. Never delete profiles, avatars or content.
        for(Map<String,Object> user:targets){
            Long id=((Number)user.get("id")).longValue();
            List<String> numbers=jdbc.queryForList("SELECT student_no FROM student WHERE user_id=?",String.class,id);
            jdbc.update("INSERT INTO account_retirement(user_id,original_username,original_student_no,retired_by,removal_type) VALUES (?,?,?,?,'DELETED')",id,user.get("username"),numbers.isEmpty()?null:numbers.get(0),actor);
            String tombstone="deleted_"+id+"_"+UUID.randomUUID().toString().substring(0,8);
            jdbc.update("UPDATE sys_user SET username=?,status=0,updated_at=CURRENT_TIMESTAMP WHERE id=?",tombstone,id);
            // Student number, class membership, contact information and all relationships stay intact.
            jdbc.update("UPDATE student SET status=0,updated_at=CURRENT_TIMESTAMP WHERE user_id=?",id);
            audit("删除账号（保留全部数据）","userId="+id+"; originalUsername="+user.get("username")+"; logicalDelete=true; contentPreserved=true; authorshipPreserved=true; classMembershipPreserved=true; recordsAndScoresPreserved=true");
        }
        return users.size();
    }
    @Transactional public void retire(Long id,boolean studentId,String confirmation) {
        if(studentId){ownership.requireStudent(id);id=jdbc.queryForObject("SELECT user_id FROM student WHERE id=?",Long.class,id);}
        else if(!SecurityUtils.isAdmin())throw new BizException(403,"仅管理员可退役教学账号");
        if(id.equals(SecurityUtils.requireUser().getUserId()))throw new BizException(409,"不能退役当前登录账号");
        List<Map<String,Object>> users=jdbc.queryForList("SELECT * FROM sys_user WHERE id=? FOR UPDATE",id);
        if(users.isEmpty())throw new BizException(404,"账号不存在");
        Map<String,Object> user=users.get(0);
        String expected=studentId?jdbc.queryForObject("SELECT student_no FROM student WHERE user_id=?",String.class,id):String.valueOf(user.get("username"));
        if(!Objects.equals(confirmation,expected))throw new BizException(400,"请准确输入当前登录名或学号确认退役");
        if("ADMIN".equals(user.get("role")))throw new BizException(409,"管理员账号请先移交职责并降为教师，再退役");
        requireNotRetired(id);
        if(jdbc.queryForObject("SELECT COUNT(*) FROM exam WHERE created_by=? AND status='PUBLISHED' AND end_time>CURRENT_TIMESTAMP",Long.class,id)>0)throw new BizException(409,"账号仍负责未结束考试，请先移交或结束考试");
        if(jdbc.queryForObject("SELECT COUNT(*) FROM exam_record r JOIN student s ON s.id=r.student_id WHERE s.user_id=? AND r.record_status='ANSWERING'",Long.class,id)>0)throw new BizException(409,"学生仍在作答，不能退役");
        List<Map<String,Object>> students=jdbc.queryForList("SELECT * FROM student WHERE user_id=? FOR UPDATE",id);
        if(!students.isEmpty() && jdbc.queryForObject("SELECT COUNT(*) FROM exam_class ec JOIN exam e ON e.id=ec.exam_id JOIN student s ON s.class_id=ec.class_id WHERE s.user_id=? AND e.status='PUBLISHED' AND e.end_time>CURRENT_TIMESTAMP",Long.class,id)>0)throw new BizException(409,"学生班级仍有未结束考试，请先结束考试或转班");
        String originalNo=students.isEmpty()?null:String.valueOf(students.get(0).get("student_no"));
        jdbc.update("INSERT INTO account_retirement(user_id,original_username,original_student_no,retired_by) VALUES (?,?,?,?)",id,user.get("username"),originalNo,SecurityUtils.requireUser().getUserId());
        String tombstone="retired_"+id+"_"+UUID.randomUUID().toString().substring(0,8);
        jdbc.update("UPDATE sys_user SET username=?,status=0,updated_at=CURRENT_TIMESTAMP WHERE id=?",tombstone,id);
        jdbc.update("UPDATE student SET student_no=?,status=0,class_id=NULL,updated_at=CURRENT_TIMESTAMP WHERE user_id=?",tombstone,id);
        audit("退役账号","userId="+id+"; originalUsername="+user.get("username")+"; historyRetained=true");
    }
    @Transactional public void restore(Long id,String username,Long classId) {
        if(!SecurityUtils.isAdmin())throw new BizException(403,"恢复退役身份仅限管理员");
        jdbc.queryForList("SELECT id FROM sys_user WHERE id=? FOR UPDATE",id);
        List<Map<String,Object>> rows=jdbc.queryForList("SELECT * FROM account_retirement WHERE user_id=?",id);
        if(rows.isEmpty())throw new BizException(409,"账号未退役");
        String login=username==null||username.trim().isEmpty()?String.valueOf(rows.get(0).get("original_username")):username.trim();
        if(!login.matches("[A-Za-z0-9_.-]{3,50}"))throw new BizException(400,"恢复登录名须为3至50位字母、数字或_.-");
        if(jdbc.queryForObject("SELECT COUNT(*) FROM sys_user WHERE username=? AND id<>?",Long.class,login,id)>0)throw new BizException(409,"原登录名已被使用，请指定新的登录名恢复");
        boolean deleted="DELETED".equals(rows.get(0).get("removal_type"));
        if(jdbc.queryForObject("SELECT COUNT(*) FROM student WHERE user_id=?",Long.class,id)>0 && !deleted) {
            List<String> names=jdbc.queryForList("SELECT class_name FROM school_class WHERE id=? AND status=1",String.class,classId);
            if(names.isEmpty())throw new BizException(400,"恢复学生须指定启用班级");
            if(jdbc.queryForObject("SELECT COUNT(*) FROM student WHERE student_no=? AND user_id<>?",Long.class,login,id)>0)throw new BizException(409,"恢复学号已占用");
            jdbc.update("UPDATE student SET student_no=?,class_id=?,class_name=?,status=0,updated_at=CURRENT_TIMESTAMP WHERE user_id=?",login,classId,names.get(0),id);
        }
        if(deleted)jdbc.update("UPDATE student SET status=0,updated_at=CURRENT_TIMESTAMP WHERE user_id=?",id);
        jdbc.update("UPDATE sys_user SET username=?,status=0,updated_at=CURRENT_TIMESTAMP WHERE id=?",login,id);
        jdbc.update("DELETE FROM account_retirement WHERE user_id=?",id);
        audit("恢复退役账号","userId="+id+"; restoredUsername="+login+"; remainsDisabled=true");
    }
    @Transactional public void transfer(Long id,Long target) {
        if(!SecurityUtils.isAdmin())throw new BizException(403,"内容移交仅限管理员");
        if(target==null||target.equals(id))throw new BizException(400,"请选择其他在职教师或管理员");
        for(Long uid:new TreeSet<>(Arrays.asList(id,target)))if(jdbc.queryForList("SELECT id FROM sys_user WHERE id=? FOR UPDATE",uid).isEmpty())throw new BizException(404,"移交账号不存在");
        if(jdbc.queryForObject("SELECT COUNT(*) FROM sys_user WHERE id=? AND status=1 AND role IN ('ADMIN','TEACHER')",Long.class,target)==0)throw new BizException(400,"接收人须为启用的教师或管理员");
        if(jdbc.queryForObject("SELECT COUNT(*) FROM account_retirement WHERE user_id=?",Long.class,target)>0)throw new BizException(409,"接收账号已退役");
        for(String table:Arrays.asList("knowledge_point","question","exam_paper","exam"))jdbc.update("UPDATE "+table+" SET created_by=? WHERE created_by=?",target,id);
        jdbc.update("UPDATE school_class SET managed_by=? WHERE managed_by=?",target,id);
        // Historical marked_by is intentionally immutable; retirement handles those identities.
        audit("移交教学内容","source="+id+"; target="+target+"; includesTrash=true; gradingIdentityRetained=true");
    }
    private void audit(String operation,String detail){operLogService.logAs(SecurityUtils.requireUser().getUserId(),SecurityUtils.requireUser().getUsername(),operation,detail);}
}
