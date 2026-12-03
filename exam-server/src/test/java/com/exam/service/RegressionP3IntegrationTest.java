package com.exam.service;

import com.exam.common.BizException;
import com.exam.dto.BatchDeleteRequest;
import com.exam.security.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:regression_p3;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","exam.jwt-secret=integration-test-secret-at-least-32-bytes-long","exam.bootstrap-admin-password=integration-admin-password","exam.demo-data=false","exam.timeout-scan-ms=600000","exam.away-scan-ms=600000","spring.profiles.active=h2"})
@AutoConfigureMockMvc
class RegressionP3IntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired ResourceLifecycleService lifecycle;
    @Autowired DeletionWorkflowService workflow;
    @Autowired BatchDeleteService deletion;
    @Autowired ObjectMapper json;
    @Autowired MockMvc http;
    @Autowired JwtUtil jwt;
    @TempDir Path backups;
    long teacher,ownClass,foreignClass,foreignStudent,original,paper;
    String tag;
    @BeforeEach void seed(){
        tag="p3_"+UUID.randomUUID().toString().substring(0,8);as(1,"ADMIN");ReflectionTestUtils.setField(lifecycle,"backupDirectory",backups.toString());
        jdbc.update("INSERT INTO sys_user(username,password,role,real_name) VALUES (?,'unused','TEACHER',?)",tag,tag);teacher=id("sys_user","username",tag);
        jdbc.update("INSERT INTO school_class(class_name,managed_by) VALUES (?,?)",tag+"own",teacher);ownClass=id("school_class","class_name",tag+"own");
        jdbc.update("INSERT INTO school_class(class_name,managed_by) VALUES (?,1)",tag+"secret");foreignClass=id("school_class","class_name",tag+"secret");
        jdbc.update("INSERT INTO sys_user(username,password,role,real_name) VALUES (?,'unused','STUDENT',?)",tag+"s",tag+"student");long user=id("sys_user","username",tag+"s");
        jdbc.update("INSERT INTO student(user_id,student_no,name,class_id) VALUES (?,?,?,?)",user,tag+"no",tag+"secretStudent",foreignClass);foreignStudent=id("student","student_no",tag+"no");
        jdbc.update("INSERT INTO question(category_id,question_type,content,correct_answer,created_by) VALUES (1,'SINGLE',?,'A',1)",tag);original=id("question","content",tag);
        jdbc.update("INSERT INTO question_option(question_id,option_key,option_content,is_correct) VALUES (?,'A','original option',1)",original);
        jdbc.update("INSERT INTO question_knowledge(question_id,knowledge_point_id,weight) VALUES (?,1,1)",original);
        paper=newPaper(tag+"paper",original);
    }
    @AfterEach void clear(){SecurityContextHolder.clearContext();}
    long id(String table,String field,String value){return jdbc.queryForObject("SELECT id FROM "+table+" WHERE "+field+"=?",Long.class,value);}
    long count(String table,String field,long id){return jdbc.queryForObject("SELECT COUNT(*) FROM "+table+" WHERE "+field+"=?",Long.class,id);}
    void as(long user,String role){LoginUser u=new LoginUser(user,null,role.equals("ADMIN")?"admin":tag,"unused",tag,role,true);SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(u,null,u.getAuthorities()));}
    BatchDeleteRequest select(Long...ids){BatchDeleteRequest r=new BatchDeleteRequest();r.setIds(Arrays.asList(ids));return r;}
    String token(){return jwt.createToken(teacher,tag,"TEACHER","unused");}
    long newPaper(String name,long q){jdbc.update("INSERT INTO exam_paper(paper_name,total_score,pass_score,question_count,created_by) VALUES (?,2,1,1,1)",name);long p=id("exam_paper","paper_name",name);jdbc.update("INSERT INTO exam_paper_question(paper_id,question_id,question_score,sort_no) VALUES (?,?,2,1)",p,q);return p;}
    long clonePaper(){return lifecycle.copy("papers",paper);}
    long copiedQuestion(long pid){return jdbc.queryForObject("SELECT question_id FROM exam_paper_question WHERE paper_id=?",Long.class,pid);}
    String title(long pid){return jdbc.queryForObject("SELECT paper_name FROM exam_paper WHERE id=?",String.class,pid);}
    Map<String,Object> purge(long pid){String name=title(pid);lifecycle.state("papers",pid,"trash");return lifecycle.purge("papers",pid,name);}

    @Test void teacherHttpPreviewAndExecuteDenyForeignAndMixedSelectionsWithoutInformation() throws Exception {
        String token=token();SecurityContextHolder.clearContext();
        for(String type:new String[]{"classes","students"})for(String action:new String[]{"preview","execute"}){
            String body="classes".equals(type)?"{\"ids\":["+ownClass+","+foreignClass+"]}":"{\"ids\":["+foreignStudent+"]}";
            String response=http.perform(post("/api/"+type+"/batch-delete/"+action).header("Authorization","Bearer "+token).contentType("application/json").content(body)).andExpect(status().isForbidden()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
            assertFalse(response.contains(tag+"secret"));assertFalse(response.contains("dependencies"));assertFalse(response.contains("学生档案"));
        }
        assertEquals(1,count("school_class","id",ownClass));assertEquals(1,count("school_class","id",foreignClass));assertEquals(1,count("student","id",foreignStudent));
    }
    @Test void teacherLegacyEndpointAndMissingIdsAlsoUse403() throws Exception {
        String token=token();SecurityContextHolder.clearContext();
        for(String type:new String[]{"classes","students"})http.perform(post("/api/"+type+"/batch-delete").header("Authorization","Bearer "+token).contentType("application/json").content("{\"ids\":["+("classes".equals(type)?foreignClass:foreignStudent)+"]}")).andExpect(status().isForbidden());
        http.perform(post("/api/classes/batch-delete/preview").header("Authorization","Bearer "+token).contentType("application/json").content("{\"ids\":[999999999]}")).andExpect(status().isForbidden());
    }
    @Test void teacherKeepsOwnDeletionAndRechecksOwnershipAfterPreview(){
        as(teacher,"TEACHER");assertEquals(1,workflow.preview("classes",select(ownClass)).getEligibleCount());
        jdbc.update("UPDATE school_class SET managed_by=1 WHERE id=?",ownClass);
        assertEquals(403,assertThrows(BizException.class,()->workflow.execute("classes",select(ownClass))).getCode());assertEquals(1,count("school_class","id",ownClass));
        jdbc.update("UPDATE school_class SET managed_by=? WHERE id=?",teacher,ownClass);assertEquals(1,workflow.execute("classes",select(ownClass)).getDeletedCount());
    }
    @Test void paperPurgeDeletesItsOwnPrivateCopiesAndLeavesSourceAndStandaloneCopies() throws Exception {
        long p=clonePaper(),q=copiedQuestion(p),standalone=lifecycle.copy("questions",q);lifecycle.state("papers",p,"trash");
        assertEquals(1,lifecycle.paperPurgePreview(p).get("deleteCopiedQuestionCount"));Map<String,Object> result=lifecycle.purge("papers",p,title(p));
        assertEquals(1,result.get("deleteCopiedQuestionCount"));for(String table:new String[]{"question","question_option","question_knowledge"})assertEquals(0,count(table,"question".equals(table)?"id":"question_id",q));
        assertEquals(1,count("question","id",original));assertEquals(1,count("question","id",standalone));assertEquals(1,count("exam_paper","id",paper));
        byte[] bytes=Files.readAllBytes(backups.resolve((String)result.get("backupId")));assertEquals(result.get("backupSha256"),String.format("%064x",new java.math.BigInteger(1,java.security.MessageDigest.getInstance("SHA-256").digest(bytes))));
        assertTrue(json.readTree(bytes).path("tables").path("question_option").size()>0);
    }
    @Test void sharedPublicAndTransferredCopiesAreExplicitlyRetained(){
        for(String kind:new String[]{"shared","public","owner"}){
            long p=clonePaper(),q=copiedQuestion(p);
            if(kind.equals("shared"))newPaper(tag+kind,q);else if(kind.equals("public"))jdbc.update("UPDATE question SET visibility='PUBLIC' WHERE id=?",q);else jdbc.update("UPDATE question SET created_by=? WHERE id=?",teacher,q);
            Map<String,Object> result=purge(p);assertEquals(0,result.get("deleteCopiedQuestionCount"),kind);assertEquals(1,result.get("retainedQuestionCount"));assertEquals(1,count("question","id",q));
        }
    }
    @Test void removedOwnedCopyIsCleanedButNewOrdinaryBankQuestionIsKept(){
        long p=clonePaper(),q=copiedQuestion(p);jdbc.update("UPDATE exam_paper_question SET question_id=? WHERE paper_id=?",original,p);
        Map<String,Object> result=purge(p);assertEquals(1,result.get("deleteCopiedQuestionCount"));assertEquals(1,result.get("retainedQuestionCount"));assertEquals(0,count("question","id",q));assertEquals(1,count("question","id",original));
    }
    @Test void oldOrMalformedCopyMetadataNeverGuessesOwnership(){
        for(String rule:new String[]{null,"broken","{\"copyCleanup\":{\"format\":\"xxhf-paper-copy-v1\",\"paperId\":-1,\"questionIds\":[1]}}"}){
            long p=clonePaper(),q=copiedQuestion(p);jdbc.update("UPDATE exam_paper SET generation_rule=? WHERE id=?",rule,p);Map<String,Object> result=purge(p);assertEquals(0,result.get("deleteCopiedQuestionCount"));assertEquals(1,result.get("retainedQuestionCount"));assertEquals(1,count("question","id",q));
        }
    }
    @Test void copyingACopyRecordsOnlyItsOwnNewChildren(){
        long p=clonePaper(),q=copiedQuestion(p),p2=lifecycle.copy("papers",p),q2=copiedQuestion(p2);assertNotEquals(q,q2);purge(p2);assertEquals(0,count("question","id",q2));assertEquals(1,count("question","id",q));assertEquals(1,count("question","id",original));
    }
    @Test void wrongConfirmationAndBackupFailurePreservePaperAndCopies() throws Exception {
        long p=clonePaper(),q=copiedQuestion(p);lifecycle.state("papers",p,"trash");assertEquals(400,assertThrows(BizException.class,()->lifecycle.purge("papers",p,"wrong")).getCode());
        Path file=backups.resolve("not-a-directory");Files.writeString(file,"x");ReflectionTestUtils.setField(lifecycle,"backupDirectory",file.toString());assertEquals(503,assertThrows(BizException.class,()->lifecycle.purge("papers",p,title(p))).getCode());
        assertEquals(1,count("exam_paper","id",p));assertEquals(1,count("question","id",q));assertEquals(1,count("exam_paper_question","paper_id",p));
    }
    @Test void databaseFailureAfterBackupRollsBackTheWholePaperGraph(){
        long p=clonePaper(),q=copiedQuestion(p);String guard="guard_"+q;jdbc.execute("CREATE TABLE "+guard+" (qid BIGINT REFERENCES question(id))");jdbc.update("INSERT INTO "+guard+" VALUES (?)",q);lifecycle.state("papers",p,"trash");
        try {assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->lifecycle.purge("papers",p,title(p)));assertEquals(1,count("question","id",q));assertEquals(1,count("question_option","question_id",q));assertEquals(1,count("exam_paper_question","paper_id",p));assertEquals(1,count("exam_paper","id",p));}
        finally {jdbc.execute("DROP TABLE "+guard);}
    }
    @Test void paperBackupRestoresCompleteDeletedGraphIntoTheIsolatedTestDatabase() throws Exception {
        long p=clonePaper(),q=copiedQuestion(p);Map<String,Object> done=purge(p);Map<String,Object> backup=json.readValue(Files.readAllBytes(backups.resolve((String)done.get("backupId"))),Map.class);Map<String,List<Map<String,Object>>> tables=(Map)backup.get("tables");
        assertEquals("xxhf-paper-cleanup-v1",backup.get("format"));
        for(String table:new String[]{"exam_paper","question","question_option","question_knowledge","exam_paper_question","resource_trash"})for(Map<String,Object> row:tables.getOrDefault(table,Collections.emptyList())){
            jdbc.update("INSERT INTO "+table+" ("+String.join(",",row.keySet())+") VALUES ("+String.join(",",Collections.nCopies(row.size(),"?"))+")",row.values().toArray());
        }
        assertEquals(q,copiedQuestion(p));assertEquals(1,count("question_option","question_id",q));assertEquals(1,count("question_knowledge","question_id",q));assertEquals(tag,jdbc.queryForObject("SELECT content FROM question WHERE id=?",String.class,q));
        assertEquals(1,lifecycle.paperPurgePreview(p).get("deleteCopiedQuestionCount"));
    }
}
