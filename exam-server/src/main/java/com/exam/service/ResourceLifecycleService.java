package com.exam.service;

import com.exam.common.BizException;
import com.exam.security.SecurityUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.*;

/** Retirement is independent of content editing. History stays immutable; purge is explicit and backed up. */
@Service @RequiredArgsConstructor
public class ResourceLifecycleService {
    private final JdbcTemplate jdbc;
    private final OperLogService operLogService;
    private final ObjectMapper json;
    private final ArchivedAudienceService archivedAudience;
    private final PaperCopyCleanupService copyCleanup;
    @org.springframework.beans.factory.annotation.Value("${exam.lifecycle-backup-dir:./data/lifecycle-backups}") private String backupDirectory;
    private String table(String type) {
        switch(type){case "questions":return "question";case "papers":return "exam_paper";case "exams":return "exam";default:throw new BizException(400,"资源类型无效");}
    }
    private String name(String type){return "questions".equals(type)?"content":"papers".equals(type)?"paper_name":"exam_name";}
    private Map<String,Object> owned(String type,Long id,boolean lock) {
        List<Map<String,Object>> rows=jdbc.queryForList("SELECT * FROM "+table(type)+" WHERE id=?"+(lock?" FOR UPDATE":""),id);
        if(rows.isEmpty())throw new BizException(404,"资源不存在");
        Map<String,Object> row=rows.get(0);
        if(!SecurityUtils.isAdmin()&&!Objects.equals(row.get("created_by"),SecurityUtils.requireUser().getUserId()))throw new BizException(403,"仅可维护自己创建的资源");
        return row;
    }
    public Map<String,Object> references(String type,Long id) {
        Map<String,Object> row=owned(type,id,false),result=new LinkedHashMap<>();
        result.put("id",id);result.put("name",row.get(name(type)));result.put("status",row.get("status"));
        String sql="questions".equals(type)?"SELECT DISTINCT e.id,e.exam_name,e.status FROM exam e JOIN exam_paper_question pq ON pq.paper_id=e.paper_id WHERE pq.question_id=?":"papers".equals(type)?"SELECT id,exam_name,status FROM exam WHERE paper_id=?":"SELECT id,exam_name,status FROM exam WHERE id=?";
        result.put("exams",jdbc.queryForList(sql,id));
        if("questions".equals(type))result.put("papers",jdbc.queryForList("SELECT p.id,p.paper_name,p.status FROM exam_paper p JOIN exam_paper_question pq ON pq.paper_id=p.id WHERE pq.question_id=?",id));
        if("exams".equals(type))result.put("answerRecords",count("SELECT COUNT(*) FROM exam_record WHERE exam_id=?",id));
        result.put("policy","停用和移入回收站不改写历史。被考试引用的内容需复制后修改；常规删除保留答卷和成绩。管理员可使用一键清理关联，核对范围、备份并确认后销毁答卷和成绩；共享内容保留。");
        return result;
    }
    private long count(String sql,Long id){return jdbc.queryForObject(sql,Long.class,id);}
    private boolean live(String type,Long id) {
        String suffix=" AND e.status='PUBLISHED' AND e.end_time>CURRENT_TIMESTAMP";
        if("questions".equals(type))return count("SELECT COUNT(*) FROM exam e JOIN exam_paper_question pq ON pq.paper_id=e.paper_id WHERE pq.question_id=?"+suffix,id)>0;
        return count("SELECT COUNT(*) FROM exam e WHERE e.paper_id=?"+suffix,id)>0;
    }
    @Transactional public void state(String type,Long id,String action) {
        Map<String,Object> row=owned(type,id,true);String old=String.valueOf(row.get("status"));
        if("exams".equals(type)) {
            if("trash".equals(action)) {
                if("DELETED".equals(old))return;
                if(!"ARCHIVED".equals(old))throw new BizException(409,"请先结束并归档考试，再移入回收站");
                archivedAudience.release(id);remember(type,id,old);
                jdbc.update("UPDATE exam SET status='DELETED' WHERE id=?",id);
            }else if("restore".equals(action)) {
                if(!"DELETED".equals(old))throw new BizException(409,"考试不在回收站");
                jdbc.update("UPDATE exam SET status='ARCHIVED' WHERE id=?",id);
                jdbc.update("DELETE FROM resource_trash WHERE resource_type=? AND resource_id=?",type,id);
            }else throw new BizException(400,"考试仅支持移入回收站或恢复归档");
        }else {
            if(!Arrays.asList("retire","enable","trash","restore").contains(action))throw new BizException(400,"操作无效");
            if("restore".equals(action)) {if(!"0".equals(old))throw new BizException(409,"资源不在回收站");}
            else if("0".equals(old)) {if("trash".equals(action))return;throw new BizException(409,"请先从回收站恢复");}
            if(live(type,id))throw new BizException(409,"资源正在被未结束的已发布考试使用；请先结束并归档考试");
            int status="enable".equals(action)?1:"trash".equals(action)?0:2;
            if("trash".equals(action))remember(type,id,old);
            if("enable".equals(action)&&"papers".equals(type)&&count("SELECT COUNT(*) FROM exam_paper_question pq JOIN question q ON q.id=pq.question_id WHERE pq.paper_id=? AND q.status<>1",id)>0)throw new BizException(409,"试卷中有停用或回收站题目，请先恢复题目或复制替代");
            jdbc.update("UPDATE "+table(type)+" SET status=?,updated_at=CURRENT_TIMESTAMP WHERE id=?",status,id);
            if("restore".equals(action))jdbc.update("DELETE FROM resource_trash WHERE resource_type=? AND resource_id=?",type,id);
        }
        audit("资源生命周期",type+"/"+id+"; action="+action+"; previous="+old);
    }
    private void remember(String type,Long id,String status) {
        jdbc.update("DELETE FROM resource_trash WHERE resource_type=? AND resource_id=?",type,id);
        jdbc.update("INSERT INTO resource_trash(resource_type,resource_id,previous_status,deleted_by) VALUES (?,?,?,?)",type,id,status,SecurityUtils.requireUser().getUserId());
    }
    private long insertCopy(String table,Map<String,Object> input) {
        Map<String,Object> row=new LinkedHashMap<>(input);row.remove("id");
        String columns=String.join(",",row.keySet()),marks=String.join(",",Collections.nCopies(row.size(),"?"));
        org.springframework.jdbc.support.GeneratedKeyHolder key=new org.springframework.jdbc.support.GeneratedKeyHolder();
        jdbc.update(c->{java.sql.PreparedStatement ps=c.prepareStatement("INSERT INTO "+table+" ("+columns+") VALUES ("+marks+")",new String[]{"id"});int i=1;for(Object v:row.values())ps.setObject(i++,v);return ps;},key);
        return key.getKey().longValue();
    }
    private long copyQuestion(Long id) {
        Map<String,Object> row=new LinkedHashMap<>(jdbc.queryForMap("SELECT * FROM question WHERE id=?",id));
        row.put("created_by",SecurityUtils.requireUser().getUserId());row.put("status",1);row.put("visibility","PRIVATE");row.put("created_at",java.sql.Timestamp.valueOf(java.time.LocalDateTime.now()));row.put("updated_at",row.get("created_at"));
        long copied=insertCopy("question",row);
        for(String child:Arrays.asList("question_option","question_knowledge"))for(Map<String,Object> link:jdbc.queryForList("SELECT * FROM "+child+" WHERE question_id=?",id)){link.put("question_id",copied);insertCopy(child,link);}
        return copied;
    }
    @Transactional public long copy(String type,Long id) {
        Map<String,Object> row=owned(type,id,true);long copied;
        if("questions".equals(type))copied=copyQuestion(id);
        else if("papers".equals(type)) {
            row.put("created_by",SecurityUtils.requireUser().getUserId());row.put("status",1);row.put("origin","COPY");row.put("paper_type","FIXED");
            String title=String.valueOf(row.get("paper_name"));row.put("paper_name",title.substring(0,Math.min(190,title.length()))+"（副本）");
            row.put("created_at",java.sql.Timestamp.valueOf(java.time.LocalDateTime.now()));row.put("updated_at",row.get("created_at"));
            copied=insertCopy("exam_paper",row);
            List<Long> copiedQuestions=new ArrayList<>();
            for(Map<String,Object> link:jdbc.queryForList("SELECT * FROM exam_paper_question WHERE paper_id=? ORDER BY sort_no",id)) {
                long q=copyQuestion(((Number)link.get("question_id")).longValue());copiedQuestions.add(q);
                link.put("paper_id",copied);link.put("question_id",q);insertCopy("exam_paper_question",link);
            }
            copyCleanup.record(copied,id,copiedQuestions,row.get("generation_rule"));
        }else throw new BizException(400,"考试请使用新建考试重新选择班级和时间");
        audit("复制资源",type+"/"+id+" -> "+copied+"; deepCopy=true");return copied;
    }
    @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Map<String,Object> paperPurgePreview(Long id) {
        if(!SecurityUtils.isAdmin())throw new BizException(403,"彻底清理仅限管理员");
        Map<String,Object> row=owned("papers",id,false);checkPaperPurge(row);
        return copyCleanup.plan(row,false).summary();
    }
    private void checkPaperPurge(Map<String,Object> row) {
        Long id=((Number)row.get("id")).longValue();
        if(!"0".equals(String.valueOf(row.get("status"))))throw new BizException(409,"请先移入回收站");
        if(count("SELECT COUNT(*) FROM exam WHERE paper_id=?",id)>0||count("SELECT COUNT(*) FROM exam_record WHERE paper_id=?",id)>0)throw new BizException(409,"仍被考试或答卷引用；无答卷的考试可先清理，有成绩的历史试卷需保留");
    }
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.SERIALIZABLE)
    public Map<String,Object> purge(String type,Long id,String confirmation) {
        if(!SecurityUtils.isAdmin())throw new BizException(403,"彻底清理仅限管理员");
        Map<String,Object> row=owned(type,id,true);
        String title=String.valueOf(row.get(name(type)));
        if(!Objects.equals(title,confirmation))throw new BizException(400,"请准确输入资源名称/题干确认彻底清理");
        if(!("exams".equals(type)?"DELETED":"0").equals(String.valueOf(row.get("status"))))throw new BizException(409,"请先移入回收站");
        Map<String,Object> backup=new LinkedHashMap<>();backup.put("type",type);backup.put("row",row);
        PaperCopyCleanupService.Plan paperPlan=null;
        if("exams".equals(type)) {
            if(count("SELECT COUNT(*) FROM exam_record WHERE exam_id=?",id)>0)throw new BizException(409,"考试已有答卷，按成绩保留策略禁止彻底清理；可保留在回收站并随时恢复");
            backup.put("audience",jdbc.queryForList("SELECT * FROM exam_audience_archive WHERE exam_id=?",id));backup.put("archive",jdbc.queryForList("SELECT * FROM exam_archive WHERE exam_id=?",id));
        } else if("papers".equals(type)) {
            checkPaperPurge(row);paperPlan=copyCleanup.plan(row,true);
            backup.put("format","xxhf-paper-cleanup-v1");backup.put("questions",paperPlan.links);backup.put("tables",paperPlan.tables);backup.put("copyCleanup",paperPlan.summary());
        } else {
            if(count("SELECT COUNT(*) FROM exam_paper_question WHERE question_id=?",id)>0||count("SELECT COUNT(*) FROM exam_answer WHERE question_id=?",id)>0)throw new BizException(409,"题目仍被试卷或答卷引用；请先清理无历史答卷的试卷，历史题目请停用保留");
            backup.put("options",jdbc.queryForList("SELECT * FROM question_option WHERE question_id=?",id));backup.put("knowledge",jdbc.queryForList("SELECT * FROM question_knowledge WHERE question_id=?",id));
        }
        String backupId=UUID.randomUUID().toString()+".json";
        String backupSha256;
        try {
            Path directory=Paths.get(backupDirectory).toAbsolutePath().normalize();Files.createDirectories(directory);
            try {Files.setPosixFilePermissions(directory,PosixFilePermissions.fromString("rwx------"));}catch(UnsupportedOperationException ignored){}
            byte[] body=json.writeValueAsBytes(backup);if(body.length>64*1024*1024)throw new java.io.IOException("Backup too large");Path target=directory.resolve(backupId);
            try {Files.createFile(target,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));}catch(UnsupportedOperationException ignored){Files.createFile(target);}
            Files.write(target,body,StandardOpenOption.WRITE);
            // Persist the backup before committing a destructive database operation.
            try(java.nio.channels.FileChannel channel=java.nio.channels.FileChannel.open(target,StandardOpenOption.WRITE)){channel.force(true);}
            if(Files.getFileStore(directory).supportsFileAttributeView("posix"))try(java.nio.channels.FileChannel channel=java.nio.channels.FileChannel.open(directory,StandardOpenOption.READ)){channel.force(true);}
            backupSha256=String.format("%064x",new java.math.BigInteger(1,java.security.MessageDigest.getInstance("SHA-256").digest(body)));
        }catch(Exception e){throw new BizException(503,"服务器备份未能完成，已阻止彻底清理");}
        if("exams".equals(type))for(String child:Arrays.asList("exam_class","exam_student","exam_archive","exam_audience_archive"))jdbc.update("DELETE FROM "+child+" WHERE exam_id=?",id);
        if("papers".equals(type)){jdbc.update("DELETE FROM exam_paper_question WHERE paper_id=?",id);copyCleanup.removeCopies(paperPlan);}
        if("questions".equals(type))for(String child:Arrays.asList("question_option","question_knowledge"))jdbc.update("DELETE FROM "+child+" WHERE question_id=?",id);
        jdbc.update("DELETE FROM "+table(type)+" WHERE id=?",id);
        jdbc.update("DELETE FROM resource_trash WHERE resource_type=? AND resource_id=?",type,id);
        Map<String,Object> result=new LinkedHashMap<>();result.put("backupId",backupId);result.put("backupSha256",backupSha256);
        if(paperPlan!=null)result.putAll(paperPlan.summary());
        audit("彻底清理资源",type+"/"+id+"; backup="+backupId+"; sha256="+backupSha256+(paperPlan==null?"":"; deletedCopies="+paperPlan.deleted.size()+"; retained="+paperPlan.retained.size()));
        return result;
    }
    private void audit(String operation,String detail){operLogService.logAs(SecurityUtils.requireUser().getUserId(),SecurityUtils.requireUser().getUsername(),operation,detail);}
}
