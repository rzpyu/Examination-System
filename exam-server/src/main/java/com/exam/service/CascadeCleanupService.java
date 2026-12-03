package com.exam.service;

import com.exam.common.BizException;
import com.exam.security.SecurityUtils;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

/** Explicit administrative destruction. A signed preview binds the actor, scope and database state. */
@Service @RequiredArgsConstructor
public class CascadeCleanupService {
    private final JdbcTemplate jdbc;
    private final OperLogService operLogService;
    private final ObjectMapper json;
    private final KnowledgeStatService stats;
    @Value("${exam.jwt-secret}") private String secret;
    @Value("${exam.lifecycle-backup-dir:./data/lifecycle-backups}") private String backupDirectory;
    private static final List<String> TABLES=Arrays.asList("sys_user","school_class","student","knowledge_point","question_category","question","question_option","question_knowledge","exam_paper","exam_paper_question","exam","exam_class","exam_student","exam_record","exam_answer","student_knowledge_stat","sys_user_avatar","exam_event","exam_archive","exam_audience_archive","resource_trash","account_retirement");
    private static final Map<String,String> LABELS=new LinkedHashMap<>();
    static {
        String[] names={"账号","班级","学生档案","章节/知识点","题目分类","题目","选项","题目知识点关联","试卷","试卷题目关联","考试","考试班级关联","指定考生关联","答卷/成绩","作答/阅卷记录","学情统计","头像","切屏事件","考试归档","历史名单快照","回收站记录","退役身份"};
        for(int i=0;i<TABLES.size();i++)LABELS.put(TABLES.get(i),names[i]);
    }
    private static long number(Object value){return value==null?0:((Number)value).longValue();}
    private static long id(Map<String,Object> row){return number(row.get("id"));}
    private static boolean in(Set<Long> ids,Map<String,Object> row,String key){return ids.contains(number(row.get(key)));}
    private static boolean future(Object value){
        java.time.LocalDateTime time=value instanceof java.time.LocalDateTime?(java.time.LocalDateTime)value:value instanceof java.sql.Timestamp?((java.sql.Timestamp)value).toLocalDateTime():java.time.LocalDateTime.parse(String.valueOf(value).replace(' ','T'));
        return time.isAfter(java.time.LocalDateTime.now());
    }
    private void admin(){if(!SecurityUtils.isAdmin())throw new BizException(403,"关联彻底清理仅限管理员");}
    private List<Long> checked(String type,List<Long> ids){
        admin();
        if("users".equals(type)||"students".equals(type))throw new BizException(409,"账号和学生禁止关联销毁；请使用删除账号（保留全部数据）");
        if(!Arrays.asList("users","students","classes","exams","knowledge").contains(type))throw new BizException(400,"清理类型无效");
        if(ids==null||ids.isEmpty()||ids.size()>200||ids.stream().anyMatch(v->v==null||v<=0))throw new BizException(400,"请选择 1–200 项有效记录");
        return ids.stream().distinct().sorted().collect(Collectors.toList());
    }
    private Map<String,List<Map<String,Object>>> snapshot(boolean lock){
        Map<String,List<Map<String,Object>>> data=new LinkedHashMap<>();int total=0;
        for(String table:TABLES){
            String order="resource_trash".equals(table)?"resource_type,resource_id":Arrays.asList("exam_archive","exam_audience_archive").contains(table)?"exam_id":Arrays.asList("sys_user_avatar","account_retirement").contains(table)?"user_id":"id";
            // Serializable range locks also prevent new participants/dependencies appearing after validation.
            List<Map<String,Object>> rows=jdbc.queryForList("SELECT * FROM "+table+" ORDER BY "+order+" LIMIT 50001"+(lock?" FOR UPDATE":""));
            total+=rows.size();if(total>50000)throw new BizException(409,"业务数据超过在线清理上限，请使用维护窗口离线清理");
            data.put(table,rows);
        }
        return data;
    }
    private class Plan {
        Map<String,List<Map<String,Object>>> data;
        Map<String,List<Map<String,Object>>> remove=new LinkedHashMap<>(),modify=new LinkedHashMap<>();
        List<String> blockers=new ArrayList<>(),roots=new ArrayList<>();
        Set<Long> users=new TreeSet<>(),students=new TreeSet<>(),classes=new TreeSet<>(),exams=new TreeSet<>(),records=new TreeSet<>(),papers=new TreeSet<>(),questions=new TreeSet<>(),knowledge=new TreeSet<>(),recalc=new TreeSet<>();
        List<Map<String,Object>> kept=new ArrayList<>();
        boolean knowledgeMode;
        Plan(Map<String,List<Map<String,Object>>> data){this.data=data;for(String t:TABLES){remove.put(t,new ArrayList<>());modify.put(t,new ArrayList<>());}}
        void deleting(String table,java.util.function.Predicate<Map<String,Object>> match){remove.get(table).addAll(data.get(table).stream().filter(match).collect(Collectors.toList()));}
        boolean deleted(String table,Map<String,Object> row){return remove.get(table).contains(row);}
        void change(String table,Map<String,Object> row,String key,Object value){Map<String,Object> copy=new LinkedHashMap<>(row);copy.put(key,value);modify.get(table).add(copy);}
        void keep(String table,Map<String,Object> row,String reason){Map<String,Object> item=new LinkedHashMap<>();item.put("type",LABELS.get(table));item.put("id",id(row));item.put("name",row.getOrDefault("paper_name",row.getOrDefault("content",row.getOrDefault("name",""))));item.put("reason",reason);kept.add(item);}
    }
    private Set<Long> values(List<Map<String,Object>> rows,String field){return rows.stream().map(r->number(r.get(field))).collect(Collectors.toCollection(TreeSet::new));}
    private Plan plan(String type,List<Long> ids,Map<String,List<Map<String,Object>>> data){
        Plan p=new Plan(data);
        boolean knowledgeMode="knowledge".equals(type);
        p.knowledgeMode=knowledgeMode;
        Set<Long> selectedKnowledge=new TreeSet<>(),rootQuestions=new TreeSet<>(),dependentPapers=new TreeSet<>();
        String rootTable="users".equals(type)?"sys_user":"students".equals(type)?"student":"classes".equals(type)?"school_class":knowledgeMode?"knowledge_point":"exam";
        for(Long root:ids){
            Map<String,Object> row=data.get(rootTable).stream().filter(r->id(r)==root).findFirst().orElseThrow(()->new BizException(409,"所选记录已不存在，请刷新列表"));
            p.roots.add(root+" · "+row.get("users".equals(type)?"username":"students".equals(type)?"student_no":"classes".equals(type)?"class_name":knowledgeMode?"name":"exam_name"));
        }
        if("users".equals(type))p.users.addAll(ids);
        if("classes".equals(type))p.classes.addAll(ids);
        if("students".equals(type))p.students.addAll(ids);
        if("exams".equals(type))p.exams.addAll(ids);
        if(knowledgeMode){
            selectedKnowledge.addAll(KnowledgeDeletionService.subtree(data.get("knowledge_point"),ids));
            for(Map<String,Object> q:data.get("question"))if(in(selectedKnowledge,q,"category_id")||in(selectedKnowledge,q,"primary_knowledge_point_id"))rootQuestions.add(id(q));
            for(Map<String,Object> link:data.get("question_knowledge"))if(in(selectedKnowledge,link,"knowledge_point_id"))rootQuestions.add(number(link.get("question_id")));
            for(Map<String,Object> link:data.get("exam_paper_question"))if(in(rootQuestions,link,"question_id"))dependentPapers.add(number(link.get("paper_id")));
            for(Map<String,Object> e:data.get("exam"))if(in(dependentPapers,e,"paper_id"))p.exams.add(id(e));
            Set<Long> answerRecords=new TreeSet<>();for(Map<String,Object> a:data.get("exam_answer"))if(in(rootQuestions,a,"question_id"))answerRecords.add(number(a.get("record_id")));
            for(Map<String,Object> r:data.get("exam_record"))if(in(dependentPapers,r,"paper_id")||answerRecords.contains(id(r)))p.exams.add(number(r.get("exam_id")));
        }
        boolean expanded;
        do{
            int size=p.users.size()+p.classes.size()+p.students.size();
            for(Map<String,Object> row:data.get("school_class"))if(in(p.users,row,"managed_by"))p.classes.add(id(row));
            for(Map<String,Object> row:data.get("student"))if(in(p.users,row,"user_id")||in(p.classes,row,"class_id")||p.students.contains(id(row))){p.students.add(id(row));p.users.add(number(row.get("user_id")));}
            expanded=size!=p.users.size()+p.classes.size()+p.students.size();
        }while(expanded);
        if(!p.users.isEmpty())p.blockers.add("清理范围包含账号或学生，已阻止关联销毁；删除账号必须保留全部数据，请转班或使用保留数据删除");
        for(Map<String,Object> row:data.get("sys_user"))if(p.users.contains(id(row))){
            if(id(row)==SecurityUtils.requireUser().getUserId())p.blockers.add("不能销毁当前登录账号");
            if("ADMIN".equals(row.get("role")))p.blockers.add("管理员账号不能直接销毁，请先移交权限并调整角色："+row.get("username"));
        }
        for(Map<String,Object> row:data.get("student"))if(p.students.contains(id(row))){
            Map<String,Object> user=data.get("sys_user").stream().filter(u->id(u)==number(row.get("user_id"))).findFirst().orElse(null);
            if(user==null||!"STUDENT".equals(user.get("role")))p.blockers.add("学生关联账号异常，已阻止清理："+row.get("student_no"));
        }
        for(Map<String,Object> row:data.get("exam"))if(in(p.users,row,"created_by"))p.exams.add(id(row));
        Set<Long> affectedExams=new TreeSet<>(p.exams);
        for(Map<String,Object> row:data.get("exam_class"))if(in(p.classes,row,"class_id")||data.get("student").stream().anyMatch(s->p.students.contains(id(s))&&Objects.equals(s.get("class_id"),row.get("class_id"))))affectedExams.add(number(row.get("exam_id")));
        for(Map<String,Object> row:data.get("exam_student"))if(in(p.students,row,"student_id"))affectedExams.add(number(row.get("exam_id")));
        for(Map<String,Object> row:data.get("exam_record"))if(in(p.exams,row,"exam_id")||in(p.students,row,"student_id")){
            p.records.add(id(row));p.recalc.add(number(row.get("student_id")));affectedExams.add(number(row.get("exam_id")));
            if("ANSWERING".equals(row.get("record_status")))p.blockers.add("答卷仍在作答："+id(row));
        }
        for(Map<String,Object> row:data.get("exam"))if(affectedExams.contains(id(row))&&"PUBLISHED".equals(row.get("status"))&&future(row.get("end_time")))p.blockers.add("考试尚未结束，请先停止考试："+row.get("exam_name"));
        p.deleting("exam",r->p.exams.contains(id(r)));
        p.deleting("exam_record",r->p.records.contains(id(r)));
        p.deleting("exam_answer",r->in(p.records,r,"record_id"));
        if(knowledgeMode){Set<Long> recordIds=values(data.get("exam_record"),"id");for(Map<String,Object> a:data.get("exam_answer"))if(in(rootQuestions,a,"question_id")&&!recordIds.contains(number(a.get("record_id")))&&!p.deleted("exam_answer",a))p.remove.get("exam_answer").add(a);}
        p.deleting("exam_event",r->in(p.records,r,"record_id"));
        p.deleting("exam_class",r->in(p.exams,r,"exam_id")||in(p.classes,r,"class_id"));
        p.deleting("exam_student",r->in(p.exams,r,"exam_id")||in(p.students,r,"student_id"));
        p.deleting("exam_archive",r->in(p.exams,r,"exam_id"));
        p.deleting("exam_audience_archive",r->in(p.exams,r,"exam_id"));
        // Only delete orphaned content. Other exams, papers and answers keep their shared versions.
        Set<Long> contentOwners=new TreeSet<>(p.users);contentOwners.addAll(values(p.remove.get("exam"),"created_by"));
        Set<Long> candidatePapers=new TreeSet<>();for(Map<String,Object> r:data.get("exam_paper"))if(in(p.users,r,"created_by"))candidatePapers.add(id(r));candidatePapers.addAll(values(p.remove.get("exam"),"paper_id"));
        if(knowledgeMode){candidatePapers.clear();candidatePapers.addAll(dependentPapers);}
        for(Map<String,Object> row:data.get("exam_paper"))if(candidatePapers.contains(id(row))){
            if(!knowledgeMode&&!in(contentOwners,row,"created_by")){p.keep("exam_paper",row,"属于其他内容所有者，保留原试卷");continue;}
            boolean used=data.get("exam").stream().anyMatch(r->number(r.get("paper_id"))==id(row)&&!p.deleted("exam",r))||data.get("exam_record").stream().anyMatch(r->number(r.get("paper_id"))==id(row)&&!p.deleted("exam_record",r));
            if(!used)p.papers.add(id(row));else p.keep("exam_paper",row,"其他考试/答卷仍使用；保留共享内容，必要时移交当前管理员");
        }
        p.deleting("exam_paper",r->p.papers.contains(id(r)));p.deleting("exam_paper_question",r->in(p.papers,r,"paper_id"));
        Set<Long> candidateQuestions=values(p.remove.get("exam_paper_question"),"question_id");for(Map<String,Object> r:data.get("question"))if(in(p.users,r,"created_by"))candidateQuestions.add(id(r));
        if(knowledgeMode){for(Map<String,Object> q:data.get("question"))if(candidateQuestions.contains(id(q))&&!rootQuestions.contains(id(q)))p.keep("question",q,"不属于所选章节/知识点，保留原题目");candidateQuestions.clear();candidateQuestions.addAll(rootQuestions);}
        for(Map<String,Object> row:data.get("question"))if(candidateQuestions.contains(id(row))){
            if(!knowledgeMode&&!in(contentOwners,row,"created_by")){p.keep("question",row,"属于其他内容所有者，保留原题目");continue;}
            boolean used=data.get("exam_paper_question").stream().anyMatch(r->number(r.get("question_id"))==id(row)&&!p.deleted("exam_paper_question",r))||data.get("exam_answer").stream().anyMatch(r->number(r.get("question_id"))==id(row)&&!p.deleted("exam_answer",r));
            if(!used)p.questions.add(id(row));else p.keep("question",row,"其他试卷/答卷仍引用；保留共享内容，必要时移交当前管理员");
        }
        p.deleting("question",r->p.questions.contains(id(r)));p.deleting("question_option",r->in(p.questions,r,"question_id"));p.deleting("question_knowledge",r->in(p.questions,r,"question_id"));
        if(knowledgeMode){
            for(Map<String,Object> link:data.get("question_knowledge"))if(in(selectedKnowledge,link,"knowledge_point_id")&&!p.deleted("question_knowledge",link))p.remove.get("question_knowledge").add(link);
            for(Map<String,Object> row:data.get("student_knowledge_stat"))if(in(selectedKnowledge,row,"knowledge_point_id"))p.recalc.add(number(row.get("student_id")));
            p.recalc.retainAll(values(data.get("student"),"id"));
        }
        p.recalc.removeAll(p.students);
        p.deleting("student_knowledge_stat",r->in(p.students,r,"student_id")||in(p.recalc,r,"student_id")||(knowledgeMode&&in(selectedKnowledge,r,"knowledge_point_id")));
        for(Map<String,Object> row:data.get("knowledge_point"))if(in(p.users,row,"created_by"))p.knowledge.add(id(row));
        if(knowledgeMode)p.knowledge.addAll(selectedKnowledge);
        boolean changed;
        do{changed=false;for(Map<String,Object> row:data.get("knowledge_point"))if(p.knowledge.contains(id(row))){
            boolean used=data.get("knowledge_point").stream().anyMatch(r->number(r.get("parent_id"))==id(row)&&!p.knowledge.contains(id(r)))||data.get("question").stream().anyMatch(r->(number(r.get("category_id"))==id(row)||number(r.get("primary_knowledge_point_id"))==id(row))&&!p.deleted("question",r))||data.get("question_knowledge").stream().anyMatch(r->number(r.get("knowledge_point_id"))==id(row)&&!p.deleted("question_knowledge",r))||data.get("student_knowledge_stat").stream().anyMatch(r->number(r.get("knowledge_point_id"))==id(row)&&!p.deleted("student_knowledge_stat",r));
            if(used){p.knowledge.remove(id(row));p.keep("knowledge_point",row,"仍有保留的子知识点、题目或学情统计；移交当前管理员");changed=true;}
        }}while(changed);
        if(knowledgeMode&&!p.knowledge.containsAll(selectedKnowledge))p.blockers.add("所选分支仍有无法完整清理的引用，已阻止整批操作");
        p.deleting("knowledge_point",r->p.knowledge.contains(id(r)));
        p.deleting("student",r->p.students.contains(id(r)));p.deleting("sys_user",r->p.users.contains(id(r)));p.deleting("sys_user_avatar",r->in(p.users,r,"user_id"));p.deleting("account_retirement",r->in(p.users,r,"user_id"));
        p.deleting("school_class",r->p.classes.contains(id(r)));
        p.deleting("resource_trash",r->"exams".equals(r.get("resource_type"))?in(p.exams,r,"resource_id"):"papers".equals(r.get("resource_type"))?in(p.papers,r,"resource_id"):"questions".equals(r.get("resource_type"))&&in(p.questions,r,"resource_id"));
        long actor=SecurityUtils.requireUser().getUserId();
        for(String table:Arrays.asList("knowledge_point","question","exam_paper"))for(Map<String,Object> row:data.get(table))if(!p.deleted(table,row)&&in(p.users,row,"created_by"))p.change(table,row,"created_by",actor);
        for(Map<String,Object> row:data.get("exam_answer"))if(!p.deleted("exam_answer",row)&&in(p.users,row,"marked_by"))p.change("exam_answer",row,"marked_by",null);
        for(Map<String,Object> row:data.get("exam_audience_archive"))if(!p.deleted("exam_audience_archive",row)){
            try{
                Map<String,Object> audience=json.readValue(String.valueOf(row.get("audience_json")),new TypeReference<Map<String,Object>>(){});
                boolean modified=removeAudience(audience,"classes",p.classes,false)|removeAudience(audience,"students",p.students,false)|removeAudience(audience,"legacyStudentIds",p.students,true);
                if(modified)p.change("exam_audience_archive",row,"audience_json",json.writeValueAsString(audience));
            }catch(Exception e){p.blockers.add("历史名单快照无法解析，已阻止清理：考试 "+row.get("exam_id"));}
        }
        return p;
    }
    @SuppressWarnings("unchecked") private boolean removeAudience(Map<String,Object> audience,String key,Set<Long> ids,boolean scalar){
        Object raw=audience.get(key);if(!(raw instanceof List))return false;
        List<Object> list=(List<Object>)raw;return list.removeIf(v->ids.contains(number(scalar?v:((Map<?,?>)v).get("id"))));
    }
    private String digest(Object value){try{return HexFormatCompat.sha(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(value)));}catch(Exception e){throw new IllegalStateException(e);}}
    private String sign(String value){try{Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));return Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
    private String token(String type,List<Long> ids,Map<String,List<Map<String,Object>>> data,long issued){String body=SecurityUtils.requireUser().getUserId()+":"+type+":"+ids+":"+issued+":"+digest(data);return issued+"."+sign(body);}
    private Map<String,Object> summary(Plan p){
        Map<String,Object> out=new LinkedHashMap<>();List<Map<String,Object>> items=new ArrayList<>();
        for(String t:TABLES)if(!p.remove.get(t).isEmpty()||!p.modify.get(t).isEmpty()){Map<String,Object> item=new LinkedHashMap<>();item.put("type",LABELS.get(t));item.put("deleted",p.remove.get(t).size());item.put("updated",p.modify.get(t).size());items.add(item);}
        out.put("roots",p.roots);out.put("items",items);out.put("preserved",p.kept);out.put("blockers",p.blockers.stream().distinct().collect(Collectors.toList()));out.put("canExecute",p.blockers.isEmpty());out.put("recalculatedStudents",p.recalc.size());
        List<Map<String,Object>> scope=new ArrayList<>();
        for(String t:Arrays.asList("school_class","exam","exam_paper","question","knowledge_point"))for(Map<String,Object> row:p.remove.get(t)){
            Map<String,Object> item=new LinkedHashMap<>();item.put("type",LABELS.get(t));item.put("id",id(row));String title=String.valueOf(row.get("school_class".equals(t)?"class_name":"exam".equals(t)?"exam_name":"exam_paper".equals(t)?"paper_name":"knowledge_point".equals(t)?"name":"content"));item.put("name",title.substring(0,Math.min(300,title.length())));scope.add(item);
        }
        out.put("scopeCount",scope.size());out.put("scope",scope.subList(0,Math.min(200,scope.size())));
        out.put("confirmation","彻底销毁 "+p.roots.size()+" 项");out.put("policy","管理员专用：先备份再原子删除。关联答卷、成绩、切屏记录会永久删除；共享内容保留，属于被删账号的共享内容移交当前管理员；其他答卷的阅卷人关联置空但分数保留；保留操作审计和服务器备份。班级清理只删除本班学生数据，不销毁其他班级共用的考试。");
        if(p.knowledgeMode)out.put("policy","章节清理将销毁全部下级、关联题目（含停用、回收站及固定卷）、使用这些题目的整份试卷和相关整场考试的全部答卷/成绩。可能影响混合其他章节出题的考试及其中全部考生，务必核对考试和答卷数量；不属于所选分支的题目、学生账号、班级保留。未结束考试会阻止清理。先保存服务器备份，操作审计保留。");
        return out;
    }
    public Map<String,Object> preview(String type,List<Long> input){List<Long> ids=checked(type,input);Map<String,List<Map<String,Object>>> data=snapshot(false);Map<String,Object> out=summary(plan(type,ids,data));long issued=Instant.now().getEpochSecond();out.put("planToken",token(type,ids,data,issued));out.put("expiresAt",Instant.ofEpochSecond(issued+600).toString());return out;}

    @Transactional(isolation=Isolation.SERIALIZABLE,timeout=60)
    public Map<String,Object> execute(String type,List<Long> input,String planToken,String confirmation){
        List<Long> ids=checked(type,input);long issued;
        try{issued=Long.parseLong(planToken.split("\\.")[0]);}catch(Exception e){throw new BizException(409,"清理预览无效，请重新预检");}
        long now=Instant.now().getEpochSecond();if(issued>now||now-issued>600)throw new BizException(409,"清理预览已过期，请重新预检");
        Map<String,List<Map<String,Object>>> data=snapshot(true);
        long actor=SecurityUtils.requireUser().getUserId();
        if(data.get("sys_user").stream().noneMatch(r->id(r)==actor&&"ADMIN".equals(r.get("role"))&&number(r.get("status"))==1))throw new BizException(403,"管理员状态已变更，请重新登录");
        if(!MessageDigest.isEqual(token(type,ids,data,issued).getBytes(StandardCharsets.UTF_8),planToken.getBytes(StandardCharsets.UTF_8)))throw new BizException(409,"数据或关联关系已变化，请重新预检后确认");
        Plan p=plan(type,ids,data);Map<String,Object> result=summary(p);
        if(!p.blockers.isEmpty())throw new BizException(409,String.join("；",p.blockers.subList(0,Math.min(8,p.blockers.size()))));
        if(!Objects.equals(result.get("confirmation"),confirmation))throw new BizException(400,"请输入预览中显示的完整确认文字");
        Map<String,Object> backup=new LinkedHashMap<>();backup.put("format","xxhf-cascade-cleanup-v1");backup.put("createdAt",Instant.now().toString());backup.put("actorId",SecurityUtils.requireUser().getUserId());backup.put("type",type);backup.put("rootIds",ids);backup.put("summary",result);backup.put("tables",data);
        String backupId=UUID.randomUUID()+".json",sha;
        try{
            byte[] body=json.writeValueAsBytes(backup);if(body.length>64*1024*1024)throw new IllegalStateException("Backup too large");sha=HexFormatCompat.sha(MessageDigest.getInstance("SHA-256").digest(body));
            Path dir=Paths.get(backupDirectory).toAbsolutePath().normalize();Files.createDirectories(dir);try{Files.setPosixFilePermissions(dir,PosixFilePermissions.fromString("rwx------"));}catch(UnsupportedOperationException ignored){}
            Path target=dir.resolve(backupId);Files.write(target,body,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE);try{Files.setPosixFilePermissions(target,PosixFilePermissions.fromString("rw-------"));}catch(UnsupportedOperationException ignored){}
            try(FileChannel file=FileChannel.open(target,StandardOpenOption.WRITE)){file.force(true);}
            if(Files.getFileStore(dir).supportsFileAttributeView("posix"))try(FileChannel directory=FileChannel.open(dir,StandardOpenOption.READ)){directory.force(true);}
        }catch(Exception e){throw new BizException(503,"服务器备份未完成，未删除任何数据");}
        // Clear retained foreign keys before deleting users. Original values are in the durable backup.
        for(String t:TABLES)for(Map<String,Object> row:p.modify.get(t)){
            String field="exam_answer".equals(t)?"marked_by":"exam_audience_archive".equals(t)?"audience_json":"created_by";
            jdbc.update("UPDATE "+t+" SET "+field+"=? WHERE "+("exam_audience_archive".equals(t)?"exam_id":"id")+"=?",row.get(field),row.get("exam_audience_archive".equals(t)?"exam_id":"id"));
        }
        // Explicit child-first order, without disabling FK checks or deleting operational audit history.
        List<String> order=Arrays.asList("exam_event","exam_answer","exam_record","student_knowledge_stat","exam_student","exam_class","exam_archive","exam_audience_archive","exam","exam_paper_question","exam_paper","question_option","question_knowledge","question","knowledge_point","student","school_class","sys_user_avatar","account_retirement","resource_trash","sys_user");
        for(String t:order)for(Map<String,Object> row:p.remove.get(t)){
            if("resource_trash".equals(t))jdbc.update("DELETE FROM resource_trash WHERE resource_type=? AND resource_id=?",row.get("resource_type"),row.get("resource_id"));
            else {String key=Arrays.asList("exam_archive","exam_audience_archive").contains(t)?"exam_id":Arrays.asList("sys_user_avatar","account_retirement").contains(t)?"user_id":"id";jdbc.update("DELETE FROM "+t+" WHERE "+key+"=?",row.get(key));}
        }
        for(Long sid:p.recalc)stats.recalcStudent(sid);
        operLogService.logAs(SecurityUtils.requireUser().getUserId(),SecurityUtils.requireUser().getUsername(),"备份并彻底销毁关联数据","type="+type+"; ids="+ids+"; backup="+backupId+"; sha256="+sha+"; counts="+safeJson(result.get("items")));
        result.put("backupId",backupId);result.put("backupSha256",sha);result.put("completed",true);return result;
    }
    private String safeJson(Object value){try{return json.writeValueAsString(value);}catch(Exception e){throw new IllegalStateException(e);}}
    private static class HexFormatCompat {static String sha(byte[] bytes){StringBuilder out=new StringBuilder();for(byte b:bytes)out.append(String.format("%02x",b&255));return out.toString();}}
}
