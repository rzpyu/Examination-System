package com.exam.service;

import com.exam.common.BizException;
import com.exam.dto.BatchDeleteRequest;
import com.exam.security.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:preserve_delete;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","exam.jwt-secret=preserve-delete-test-secret-32-bytes-long","exam.bootstrap-admin-password=integration-admin-password","exam.demo-data=false","exam.timeout-scan-ms=600000","exam.away-scan-ms=600000","spring.profiles.active=h2"})
@AutoConfigureMockMvc
class AccountDeletionIntegrationTest {
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @Autowired BatchDeleteService deletion;
    @Autowired DeletionWorkflowService workflow;
    @Autowired AccountRetirementService lifecycle;
    @Autowired AccountService accounts;
    @Autowired CascadeCleanupService cleanup;
    @Autowired UserBatchStatusService statuses;
    @Autowired JwtUtil jwt;
    @Autowired MockMvc http;
    @Autowired UserDetailsServiceImpl identities;
    @org.springframework.boot.test.mock.mockito.SpyBean OperLogService audit;
    long teacher,user,student,klass,knowledge,question,paper,exam,record;
    String tag;
    void as(long id,String role){SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(new LoginUser(id,null,id==1?"admin":tag+"t","hashed","Tester",role,true),null,Collections.emptyList()));}
    long row(String table,String columns,Object...values){org.springframework.jdbc.support.GeneratedKeyHolder key=new org.springframework.jdbc.support.GeneratedKeyHolder();db.update(c->{java.sql.PreparedStatement s=c.prepareStatement("INSERT INTO "+table+" ("+columns+") VALUES ("+String.join(",",Collections.nCopies(values.length,"?"))+")",new String[]{"id"});for(int i=0;i<values.length;i++)s.setObject(i+1,values[i]);return s;},key);return key.getKey().longValue();}
    BatchDeleteRequest ids(Long...values){BatchDeleteRequest r=new BatchDeleteRequest();r.setIds(Arrays.asList(values));return r;}
    String snapshot() throws Exception {
        Map<String,Object> data=new TreeMap<>();
        for(String t:Arrays.asList("school_class","knowledge_point","question","question_option","question_knowledge","exam_paper","exam_paper_question","exam","exam_record","exam_answer","exam_event","exam_class","exam_student","student_knowledge_stat","resource_trash","sys_user_avatar","question_media"))data.put(t,db.queryForList("SELECT * FROM "+t));
        return json.writeValueAsString(data);
    }
    @BeforeEach void seed(){
        tag="pres"+UUID.randomUUID().toString().substring(0,8);as(1,"ADMIN");
        teacher=row("sys_user","username,password,real_name,role",tag+"t","hashed","Teacher","TEACHER");
        klass=row("school_class","class_name,managed_by",tag,teacher);
        user=row("sys_user","username,password,real_name,role",tag+"s","hashed","Student","STUDENT");
        student=row("student","user_id,student_no,name,class_id,class_name,phone",user,tag+"s","Student",klass,tag,"13800000000");
        knowledge=row("knowledge_point","name,created_by",tag,teacher);
        question=row("question","category_id,primary_knowledge_point_id,question_type,content,created_by,status",knowledge,knowledge,"SINGLE",tag,teacher,0);
        row("question_option","question_id,option_key,option_content",question,"A",tag);
        row("question_knowledge","question_id,knowledge_point_id",question,knowledge);
        db.update("INSERT INTO resource_trash(resource_type,resource_id,previous_status,deleted_by) VALUES ('questions',?,'1',?)",question,teacher);
        paper=row("exam_paper","paper_name,total_score,pass_score,question_count,created_by",tag,10,6,1,teacher);
        row("exam_paper_question","paper_id,question_id,question_score,sort_no",paper,question,10,1);
        exam=row("exam","exam_name,paper_id,start_time,end_time,duration_minutes,status,created_by",tag,paper,java.sql.Timestamp.valueOf("2020-01-01 00:00:00"),java.sql.Timestamp.valueOf("2020-01-02 00:00:00"),30,"FINISHED",teacher);
        row("exam_class","exam_id,class_id",exam,klass);row("exam_student","exam_id,student_id",exam,student);
        record=row("exam_record","exam_id,paper_id,student_id,record_status,total_score",exam,paper,student,"FINISHED",10);
        row("exam_answer","record_id,question_id,score,question_score,marked_by",record,question,10,10,teacher);
        row("exam_event","record_id,event_id,event_type",record,tag,"SCREEN_SWITCH");
        row("student_knowledge_stat","student_id,knowledge_point_id,last_exam_id",student,knowledge,exam);
        db.update("INSERT INTO sys_user_avatar(user_id,content_type,photo) VALUES (?,'image/png',?)",teacher,new byte[]{1,2,3});
        db.update("INSERT INTO question_media(id,created_by,content_type,byte_size,width,height,photo) VALUES (?,?,'image/png',3,1,1,?)",UUID.randomUUID().toString(),teacher,new byte[]{1,2,3});
    }
    @AfterEach void clear(){SecurityContextHolder.clearContext();}
    @Test void teacherDeletionPreservesAllContentAuthorsRelationsMediaAndHistoricalMarkers() throws Exception {
        String before=snapshot();assertEquals(1,workflow.preview("users",ids(teacher)).getEligibleCount());
        assertEquals(1,deletion.delete("users",ids(teacher)).getDeletedCount());assertEquals(before,snapshot());
        assertEquals("DELETED",db.queryForObject("SELECT removal_type FROM account_retirement WHERE user_id=?",String.class,teacher));
        assertEquals(0,db.queryForObject("SELECT status FROM sys_user WHERE id=?",Integer.class,teacher));
        assertTrue(accounts.pageUsers(1,200,tag+"t",null,null).getRecords().isEmpty());
        assertTrue(accounts.pageUsers(1,200,"Teacher",null,null).getRecords().stream().anyMatch(u->u.getId()==teacher&&u.isDeleted()));
    }
    @Test void studentDeletionKeepsOriginalNumberMembershipProfileAndAllScores() throws Exception {
        String before=snapshot();Map<String,Object> profile=new LinkedHashMap<>(db.queryForMap("SELECT * FROM student WHERE id=?",student));
        deletion.delete("students",ids(student));assertEquals(before,snapshot());
        Map<String,Object> after=new LinkedHashMap<>(db.queryForMap("SELECT * FROM student WHERE id=?",student));
        profile.remove("status");profile.remove("updated_at");after.remove("status");after.remove("updated_at");assertEquals(profile,after);
        assertEquals(0,db.queryForObject("SELECT status FROM student WHERE id=?",Integer.class,student));
        assertTrue(accounts.pageStudents(1,200,tag+"s",null,null).getRecords().get(0).isDeleted());
    }
    @Test void wrongAccountCancelsWholeBatchAndDuplicateDeletionIsRejected() {
        assertThrows(BizException.class,()->deletion.delete("users",ids(teacher,1L)));
        assertEquals(1,db.queryForObject("SELECT status FROM sys_user WHERE id=?",Integer.class,teacher));
        assertThrows(BizException.class,()->deletion.delete("users",ids(teacher,999999999L)));
        assertEquals(0L,db.queryForObject("SELECT COUNT(*) FROM account_retirement WHERE user_id=?",Long.class,teacher));
        deletion.delete("users",ids(teacher,teacher));assertThrows(BizException.class,()->deletion.delete("users",ids(teacher)));
    }
    @Test void oldTokensAndOrdinaryEnableCannotRestoreDeletedAccount() throws Exception {
        String token=jwt.createToken(teacher,tag+"t","TEACHER","hashed");deletion.delete("users",ids(teacher));SecurityContextHolder.clearContext();
        http.perform(get("/api/auth/me").header("Authorization","Bearer "+token)).andExpect(status().isUnauthorized());as(1,"ADMIN");
        com.exam.dto.UserBatchStatusRequest req=new com.exam.dto.UserBatchStatusRequest();req.setIds(Collections.singletonList(teacher));req.setStatus(1);
        assertThrows(BizException.class,()->statuses.update(req));
        // Even an accidental DB status change cannot bypass the deletion marker.
        db.update("UPDATE sys_user SET status=1 WHERE id=?",teacher);
        assertFalse(identities.loadUserByUsername(db.queryForObject("SELECT username FROM sys_user WHERE id=?",String.class,teacher)).isEnabled());
    }
    @Test void restoringStudentIdentityKeepsClassAndNumberAndLeavesLoginDisabled() {
        deletion.delete("students",ids(student));lifecycle.restore(user,null,null);
        assertEquals(tag+"s",db.queryForObject("SELECT username FROM sys_user WHERE id=?",String.class,user));
        assertEquals(tag+"s",db.queryForObject("SELECT student_no FROM student WHERE id=?",String.class,student));
        assertEquals(klass,db.queryForObject("SELECT class_id FROM student WHERE id=?",Long.class,student));
        assertEquals(0,db.queryForObject("SELECT status FROM sys_user WHERE id=?",Integer.class,user));
    }
    @Test void teachersCanDeleteOnlyTheirOwnStudentsWithoutLosingTheClass() {
        as(teacher,"TEACHER");assertEquals(1,deletion.delete("students",ids(student)).getDeletedCount());
        assertEquals(klass,db.queryForObject("SELECT class_id FROM student WHERE id=?",Long.class,student));
        assertThrows(BizException.class,()->deletion.delete("users",ids(user)));
    }
    @Test void answeringStudentBlocksDeletionButOwnedPublishedExamIsPreserved() throws Exception {
        db.update("UPDATE exam_record SET record_status='ANSWERING' WHERE id=?",record);
        assertThrows(BizException.class,()->deletion.delete("students",ids(student)));
        db.update("UPDATE exam SET status='PUBLISHED',end_time='2099-01-01 00:00:00' WHERE id=?",exam);
        String before=snapshot();deletion.delete("users",ids(teacher));assertEquals(before,snapshot());
    }
    @Test void cascadeAccountStudentAndClassPathsCannotDestroyAccountsOrTheirGraph() throws Exception {
        String before=snapshot();for(String type:Arrays.asList("users","students")){
            long id="users".equals(type)?teacher:student;
            assertThrows(BizException.class,()->cleanup.preview(type,Collections.singletonList(id)));
            assertThrows(BizException.class,()->cleanup.execute(type,Collections.singletonList(id),"old-token","彻底销毁 1 项"));
        }
        Map<String,Object> p=cleanup.preview("classes",Collections.singletonList(klass));assertEquals(false,p.get("canExecute"));
        assertThrows(BizException.class,()->cleanup.execute("classes",Collections.singletonList(klass),(String)p.get("planToken"),(String)p.get("confirmation")));assertEquals(before,snapshot());
    }
    @Test void failedAuditRollsBackAccountMarkerAndStudentState() {
        org.mockito.Mockito.doThrow(new IllegalStateException("test audit failure")).when(audit).logAs(org.mockito.ArgumentMatchers.anyLong(),org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.eq("删除账号（保留全部数据）"),org.mockito.ArgumentMatchers.anyString());
        assertThrows(IllegalStateException.class,()->deletion.delete("students",ids(student)));
        assertEquals(1,db.queryForObject("SELECT status FROM sys_user WHERE id=?",Integer.class,user));
        assertEquals(1,db.queryForObject("SELECT status FROM student WHERE id=?",Integer.class,student));
        assertEquals(0L,db.queryForObject("SELECT COUNT(*) FROM account_retirement WHERE user_id=?",Long.class,user));
    }
}
