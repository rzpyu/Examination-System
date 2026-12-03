package com.exam.service;

import com.exam.common.BizException;
import com.exam.dto.BatchDeleteRequest;
import com.exam.security.SecurityUtils;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.util.*;

/** Advisory preview plus explicit partial execution; every delete revalidates under its own transaction. */
@Service @RequiredArgsConstructor
public class DeletionWorkflowService {
    private final JdbcTemplate jdbc;
    private final OperLogService operLogService;
    private final BatchDeleteService deletion;
    private final ClassOwnershipService ownership;
    private final com.fasterxml.jackson.databind.ObjectMapper json;
    @Data public static class Item {
        private Long id;
        private String label;
        private boolean deletable;
        private String status;
        private String reason;
        private Map<String,Long> dependencies=new LinkedHashMap<>();
    }
    @Data public static class Report {
        private String batchId=UUID.randomUUID().toString();
        private String type;
        private int selectedCount,eligibleCount,deletedCount,blockedCount,skippedCount,failedCount;
        private List<Item> items=new ArrayList<>();
    }
    private void authorize(String type) {
        String role=SecurityUtils.requireUser().getRole();
        if(!Arrays.asList("users","students","classes").contains(type))throw new BizException("对象类型无效");
        if(!"ADMIN".equals(role) && !("TEACHER".equals(role)&&!"users".equals(type)))throw new BizException(403,"没有权限");
        Integer active=jdbc.queryForObject("SELECT COUNT(*) FROM sys_user WHERE id=? AND role=? AND status=1",Integer.class,SecurityUtils.requireUser().getUserId(),role);
        if(active==null || active==0)throw new BizException(403,"账户状态已变化，请重新登录");
    }
    @org.springframework.transaction.annotation.Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Report preview(String type,BatchDeleteRequest request) {
        authorize(type);List<Long> ids=request.checkedIds();String placeholders=String.join(",",Collections.nCopies(ids.size(),"?"));
        ownership.requireDeletionScope(type,ids,false);
        String table="users".equals(type)?"sys_user":"students".equals(type)?"student":"school_class";
        Map<Long,Map<String,Object>> records=new HashMap<>();
        for(Map<String,Object> row:jdbc.queryForList("SELECT * FROM "+table+" WHERE id IN ("+placeholders+")",ids.toArray()))records.put(((Number)row.get("id")).longValue(),row);
        Report report=new Report();report.setType(type);report.setSelectedCount(ids.size());
        Map<Long,Item> items=new LinkedHashMap<>();
        for(Long id:ids) {Item item=new Item();item.setId(id);item.setLabel(records.containsKey(id)?String.valueOf(records.get(id).get("users".equals(type)?"username":"students".equals(type)?"student_no":"class_name")):"编号"+id);items.put(id,item);}
        if("classes".equals(type)) {
            counts(items,"学生档案","SELECT class_id target_id,COUNT(*) n FROM student WHERE class_id IN ("+placeholders+") GROUP BY class_id",ids);
            counts(items,"班级考试关联","SELECT class_id target_id,COUNT(*) n FROM exam_class WHERE class_id IN ("+placeholders+") GROUP BY class_id",ids);
        } else {
            String key="users".equals(type)?"user_id":"id";
            for(String[] relation:new String[][]{{"exam_record","student_id","答卷"},{"exam_student","student_id","考生考试关联"},{"student_knowledge_stat","student_id","学情统计"},{"exam_class","class_id","班级考试关联"}})
                counts(items,relation[2],"SELECT s."+key+" target_id,COUNT(*) n FROM student s JOIN "+relation[0]+" r ON r."+relation[1]+"=s."+("exam_class".equals(relation[0])?"class_id":"id")+" WHERE s."+key+" IN ("+placeholders+") GROUP BY s."+key,ids);
            if("users".equals(type)) {
                for(String[] relation:new String[][]{{"knowledge_point","created_by","知识点"},{"question","created_by","题目（含回收站）"},{"exam_paper","created_by","试卷（含回收站）"},{"exam","created_by","考试"},{"exam_answer","marked_by","阅卷记录"},{"school_class","managed_by","负责班级"}})
                    counts(items,relation[2],"SELECT "+relation[1]+" target_id,COUNT(*) n FROM "+relation[0]+" WHERE "+relation[1]+" IN ("+placeholders+") GROUP BY "+relation[1],ids);
            } else {
                for(Map<String,Object> row:jdbc.queryForList("SELECT s.id target_id,u.role FROM student s LEFT JOIN sys_user u ON u.id=s.user_id WHERE s.id IN ("+placeholders+")",ids.toArray()))
                    if(!"STUDENT".equals(row.get("role")))items.get(((Number)row.get("target_id")).longValue()).setReason("学生档案关联账号异常，请联系管理员");
            }
        }
        for(Item item:items.values()) {
            if(!records.containsKey(item.getId())) {item.setStatus("MISSING");item.setReason("记录已不存在，执行时跳过");report.skippedCount++;}
            else {
                if("users".equals(type)&&item.getId().equals(SecurityUtils.requireUser().getUserId()))item.setReason("不能删除当前登录管理员");
                if(item.getReason()==null)item.setReason(ownership.deletionReason(type,item.getId()));
                if(item.getReason()==null&&"classes".equals(type)&&!item.getDependencies().isEmpty())item.setReason("先转出学生；实时考试需归档并释放名单，历史名单快照保留");
                if(item.getReason()==null&&!"classes".equals(type)) {
                    long userId="users".equals(type)?item.getId():((Number)records.get(item.getId()).get("user_id")).longValue();
                    if(jdbc.queryForObject("SELECT COUNT(*) FROM account_retirement WHERE user_id=?",Long.class,userId)>0)item.setReason("账号已删除或退役，全部数据保留；可由管理员恢复身份");
                    else if(jdbc.queryForObject("SELECT COUNT(*) FROM exam_record r JOIN student s ON s.id=r.student_id WHERE s.user_id=? AND r.record_status='ANSWERING'",Long.class,userId)>0)item.setReason("学生仍在考试，请先结束考试；答卷和成绩将保留");
                }
                item.setDeletable(item.getReason()==null);item.setStatus(item.isDeletable()?"ELIGIBLE":"BLOCKED");
                if(item.isDeletable())report.eligibleCount++;else report.blockedCount++;
            }
            report.items.add(item);
        }
        return report;
    }
    private void counts(Map<Long,Item> items,String label,String sql,List<Long> ids) {
        for(Map<String,Object> row:jdbc.queryForList(sql,ids.toArray())) {
            Item item=items.get(((Number)row.get("target_id")).longValue());long n=((Number)row.get("n")).longValue();
            if(item!=null&&n>0)item.getDependencies().put(label,n);
        }
    }
    public Report execute(String type,BatchDeleteRequest request) {
        Report report=preview(type,request);report.blockedCount=0;report.skippedCount=0;
        for(Item item:report.items) {
            if("MISSING".equals(item.getStatus())){item.setStatus("SKIPPED");report.skippedCount++;continue;}
            if(!item.isDeletable()){report.blockedCount++;continue;}
            BatchDeleteRequest one=new BatchDeleteRequest();one.setIds(Collections.singletonList(item.getId()));
            try {deletion.delete(type,one);item.setStatus("DELETED");item.setReason("classes".equals(type)?"已删除":"已删除账号，全部数据及原作者、班级关系保留");report.deletedCount++;}
            catch(BizException e){
                if(e.getCode()==403)throw new BizException(403,"管理权限已变化，请重新预检");
                String table="users".equals(type)?"sys_user":"students".equals(type)?"student":"school_class";
                if(jdbc.queryForObject("SELECT COUNT(*) FROM "+table+" WHERE id=?",Integer.class,item.getId())==0){item.setStatus("SKIPPED");item.setReason("记录已被其他操作删除");report.skippedCount++;}
                else {item.setStatus("BLOCKED");item.setReason(e.getMessage());report.blockedCount++;}
            }
            catch(org.springframework.dao.DataIntegrityViolationException e){item.setStatus("BLOCKED");item.setReason("关联关系发生变化，记录已保留，请重新预检");report.blockedCount++;}
            catch(RuntimeException e){item.setStatus("FAILED");item.setReason("执行失败，记录已保留，可稍后重试");report.failedCount++;}
        }
        try {
            List<Object[]> audit=new ArrayList<>();
            for(Item item:report.items)audit.add(new Object[]{SecurityUtils.requireUser().getUserId(),SecurityUtils.requireUser().getUsername(),"批量删除逐项","batch="+report.batchId+"; type="+type+"; "+json.writeValueAsString(item)});
            // Keep each detail bounded: a 200-row JSON report can exceed MySQL TEXT's 64 KiB.
            operLogService.logBatch(audit);
            Map<String,Object> summary=new LinkedHashMap<>();summary.put("batchId",report.batchId);summary.put("type",type);summary.put("selected",report.selectedCount);summary.put("deleted",report.deletedCount);summary.put("blocked",report.blockedCount);summary.put("skipped",report.skippedCount);summary.put("failed",report.failedCount);
            operLogService.logAs(SecurityUtils.requireUser().getUserId(),SecurityUtils.requireUser().getUsername(),"批量删除结果",json.writeValueAsString(summary));
        }
        catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalStateException(e);}
        return report;
    }
}
