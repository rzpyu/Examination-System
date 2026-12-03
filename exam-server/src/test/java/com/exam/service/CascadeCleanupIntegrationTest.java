package com.exam.service;

import com.exam.common.BizException;
import com.exam.security.LoginUser;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:cleanup_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000","exam.jwt-secret=cleanup-test-secret-at-least-32-bytes-long","exam.bootstrap-admin-password=integration-admin-password","exam.demo-data=false","exam.timeout-scan-ms=600000","exam.away-scan-ms=600000","spring.profiles.active=h2"})
class CascadeCleanupIntegrationTest {
    @Autowired CascadeCleanupService cleanup;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired KnowledgeDeletionService knowledgeDeletion;
    @Autowired CatalogService catalog;
    @Autowired QuestionService questionService;
    @Autowired OperLogService audit;
    @Autowired UserBatchStatusService statuses;
    @org.springframework.boot.test.mock.mockito.SpyBean KnowledgeStatService stats;
    @TempDir Path backups;
    long teacher,klass,student,user,question,paper,exam,record,knowledge;
    String tag;
    void as(long uid,String role){SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(new LoginUser(uid,null,"test"+uid,"unused","Tester",role,true),null,Collections.emptyList()));}
    long insert(String table,String columns,Object... values){String marks=String.join(",",Collections.nCopies(values.length,"?"));org.springframework.jdbc.support.GeneratedKeyHolder key=new org.springframework.jdbc.support.GeneratedKeyHolder();jdbc.update(c->{java.sql.PreparedStatement s=c.prepareStatement("INSERT INTO "+table+" ("+columns+") VALUES ("+marks+")",new String[]{"id"});for(int i=0;i<values.length;i++)s.setObject(i+1,values[i]);return s;},key);return key.getKey().longValue();}
    long count(String table){return jdbc.queryForObject("SELECT COUNT(*) FROM "+table,Long.class);}
    boolean exists(String table,long id){return jdbc.queryForObject("SELECT COUNT(*) FROM "+table+" WHERE id=?",Long.class,id)==1;}
    @BeforeEach void seed(){
        tag=UUID.randomUUID().toString().substring(0,8);as(1,"ADMIN");ReflectionTestUtils.setField(cleanup,"backupDirectory",backups.toString());
        teacher=insert("sys_user","username,password,real_name,role",tag+"t","hashed","Teacher","TEACHER");
        klass=insert("school_class","class_name,managed_by",tag,teacher);
        user=insert("sys_user","username,password,real_name,role",tag+"s","hashed","Student","STUDENT");
        student=insert("student","user_id,student_no,name,class_id",user,tag,"Student",klass);
        knowledge=insert("knowledge_point","name,created_by",tag,teacher);
        question=insert("question","category_id,primary_knowledge_point_id,question_type,content,created_by",knowledge,knowledge,"SINGLE",tag,teacher);
        insert("question_knowledge","question_id,knowledge_point_id,weight",question,knowledge,1);
        insert("question_option","question_id,option_key,option_content",question,"A","A");
        paper=insert("exam_paper","paper_name,total_score,pass_score,question_count,created_by",tag,10,6,1,teacher);
        insert("exam_paper_question","paper_id,question_id,question_score,sort_no",paper,question,10,1);
        exam=insert("exam","exam_name,paper_id,start_time,end_time,duration_minutes,status,created_by",tag,paper,java.sql.Timestamp.valueOf("2020-01-01 00:00:00"),java.sql.Timestamp.valueOf("2020-01-02 00:00:00"),30,"ARCHIVED",teacher);
        insert("exam_class","exam_id,class_id",exam,klass);insert("exam_student","exam_id,student_id",exam,student);
        record=insert("exam_record","exam_id,paper_id,student_id,record_status,total_score",exam,paper,student,"FINISHED",10);
        insert("exam_answer","record_id,question_id,student_answer,score,question_score,marked_by",record,question,"A",10,10,teacher);
        insert("exam_event","record_id,event_id,event_type",record,tag,"SCREEN_SWITCH");
        insert("student_knowledge_stat","student_id,knowledge_point_id,last_exam_id",student,knowledge,exam);
        jdbc.update("INSERT INTO exam_audience_archive(exam_id,audience_json) VALUES (?,?)",exam,"{\"classes\":[{\"id\":"+klass+"}],\"legacyStudentIds\":["+student+"],\"students\":[{\"id\":"+student+",\"name\":\"Student\"}]}");
    }
    @AfterEach void clear(){SecurityContextHolder.clearContext();org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();}
    Map<String,Object> preview(String type,long id){return cleanup.preview(type,Collections.singletonList(id));}
    Map<String,Object> execute(String type,long id,Map<String,Object> plan){return cleanup.execute(type,Collections.singletonList(id),(String)plan.get("planToken"),(String)plan.get("confirmation"));}

    @Test void accountCleanupIsRejectedAndAllAccountContentRemains() throws Exception {
        assertEquals(409,assertThrows(BizException.class,()->preview("users",teacher)).getCode());
        assertThrows(BizException.class,()->cleanup.execute("users",Collections.singletonList(teacher),"old-token","彻底销毁 1 项"));
        for(String t:Arrays.asList("sys_user","school_class","student","exam","exam_record","question","exam_paper","knowledge_point"))assertTrue(exists(t,"sys_user".equals(t)?teacher:"school_class".equals(t)?klass:"student".equals(t)?student:"exam".equals(t)?exam:"exam_record".equals(t)?record:"question".equals(t)?question:"exam_paper".equals(t)?paper:knowledge));
        try(java.util.stream.Stream<Path> files=Files.list(backups)){assertEquals(0,files.count());}
    }
    @Test void studentCleanupIsRejectedAndArchivedAudienceIsUnchanged() {
        String audience=jdbc.queryForObject("SELECT audience_json FROM exam_audience_archive WHERE exam_id=?",String.class,exam);
        assertThrows(BizException.class,()->preview("students",student));assertTrue(exists("student",student));assertTrue(exists("exam_record",record));
        assertEquals(audience,jdbc.queryForObject("SELECT audience_json FROM exam_audience_archive WHERE exam_id=?",String.class,exam));
    }
    @Test void sharedContentRetainsOriginalAuthorAndMarkerWhenCascadeRemovalIsRejected(){
        assertThrows(BizException.class,()->preview("users",teacher));
        assertEquals(teacher,jdbc.queryForObject("SELECT created_by FROM exam_paper WHERE id=?",Long.class,paper));
        assertEquals(teacher,jdbc.queryForObject("SELECT marked_by FROM exam_answer WHERE record_id=?",Long.class,record));assertTrue(exists("exam_record",record));
    }
    @Test void examCleanupRecalculatesRemainingStudentStatistics(){
        Map<String,Object> plan=preview("exams",exam);assertEquals(1,plan.get("recalculatedStudents"));execute("exams",exam,plan);
        assertTrue(exists("student",student));assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM student_knowledge_stat WHERE student_id=?",Long.class,student));assertFalse(exists("exam",exam));
    }
    @Test void previewChangeAndTamperingPreventAnyDeletion(){
        Map<String,Object> plan=preview("exams",exam);jdbc.update("UPDATE exam SET exam_name='changed' WHERE id=?",exam);
        assertThrows(BizException.class,()->execute("exams",exam,plan));assertTrue(exists("exam_record",record));
        Map<String,Object> fresh=preview("exams",exam);fresh.put("planToken",fresh.get("planToken")+"x");assertThrows(BizException.class,()->execute("exams",exam,fresh));
    }
    @Test void activeExamAndAnsweringRecordsBlockCleanup(){
        jdbc.update("UPDATE exam SET status='PUBLISHED',end_time=? WHERE id=?",java.sql.Timestamp.valueOf("2099-01-01 00:00:00"),exam);
        Map<String,Object> plan=preview("classes",klass);assertEquals(false,plan.get("canExecute"));assertThrows(BizException.class,()->execute("classes",klass,plan));assertTrue(exists("student",student));
        jdbc.update("UPDATE exam SET status='ARCHIVED' WHERE id=?",exam);jdbc.update("UPDATE exam_record SET record_status='ANSWERING' WHERE id=?",record);
        assertThrows(BizException.class,()->preview("students",student));
    }
    @Test void teacherCannotPreviewOrExecuteAndAdministratorCannotRemoveSelf(){
        Map<String,Object> plan=preview("exams",exam);as(teacher,"TEACHER");assertThrows(BizException.class,()->preview("exams",exam));assertThrows(BizException.class,()->execute("exams",exam,plan));
        as(1,"ADMIN");assertThrows(BizException.class,()->preview("users",1));
    }
    @Test void backupFailureOrWrongConfirmationLeavesEntireGraphIntact() throws Exception {
        Map<String,Object> plan=preview("exams",exam);
        assertThrows(BizException.class,()->cleanup.execute("exams",Collections.singletonList(exam),(String)plan.get("planToken"),"wrong"));
        Path file=backups.resolve("file");Files.write(file,new byte[]{1});ReflectionTestUtils.setField(cleanup,"backupDirectory",file.toString());
        BizException error=assertThrows(BizException.class,()->execute("exams",exam,plan));assertEquals(503,error.getCode());assertTrue(exists("sys_user",teacher));assertTrue(exists("exam_record",record));assertTrue(exists("question",question));
    }
    @Test void classCleanupCannotCascadeDeleteStudentAccounts(){
        Map<String,Object> plan=preview("classes",klass);assertEquals(false,plan.get("canExecute"));assertThrows(BizException.class,()->execute("classes",klass,plan));
        assertTrue(exists("school_class",klass));assertTrue(exists("student",student));assertTrue(exists("sys_user",user));assertTrue(exists("exam",exam));
    }
    @Test void failureAfterDeletionRollsBackEverythingButKeepsBackup() throws Exception {
        Map<String,Object> plan=preview("exams",exam);
        org.mockito.Mockito.doThrow(new IllegalStateException("test recalculation failure")).when(stats).recalcStudent(student);
        assertThrows(IllegalStateException.class,()->execute("exams",exam,plan));assertTrue(exists("exam",exam));assertTrue(exists("exam_record",record));assertTrue(exists("question",question));
        try(java.util.stream.Stream<Path> files=Files.list(backups)){assertEquals(1,files.count());}
    }
    @Test void expiredPlansAndCrossRootReplayAreRejected(){
        Map<String,Object> plan=preview("exams",exam);
        assertThrows(BizException.class,()->cleanup.execute("exams",Collections.singletonList(exam),"1.invalid",(String)plan.get("confirmation")));
        assertThrows(BizException.class,()->cleanup.execute("students",Collections.singletonList(student),(String)plan.get("planToken"),(String)plan.get("confirmation")));
        assertTrue(exists("sys_user",teacher));
    }
    @Test void foreignOwnedOrphanQuestionIsKept(){
        jdbc.update("UPDATE question SET created_by=1 WHERE id=?",question);
        execute("exams",exam,preview("exams",exam));assertTrue(exists("question",question));assertFalse(exists("exam_paper",paper));assertTrue(exists("knowledge_point",knowledge));
    }
    @Test void concurrentDuplicateExecutionCanOnlyCommitOnce() throws Exception {
        Map<String,Object> plan=preview("exams",exam);java.util.concurrent.ExecutorService pool=java.util.concurrent.Executors.newFixedThreadPool(2);java.util.concurrent.CyclicBarrier barrier=new java.util.concurrent.CyclicBarrier(2);
        java.util.concurrent.Callable<Boolean> work=()->{as(1,"ADMIN");try{barrier.await();execute("exams",exam,plan);return true;}catch(RuntimeException e){return false;}finally{SecurityContextHolder.clearContext();}};
        try{java.util.concurrent.Future<Boolean> a=pool.submit(work),b=pool.submit(work);assertNotEquals(a.get(20,java.util.concurrent.TimeUnit.SECONDS),b.get(20,java.util.concurrent.TimeUnit.SECONDS));assertTrue(exists("sys_user",teacher));assertFalse(exists("exam_record",record));}finally{pool.shutdownNow();}
    }
    @Test void emptyChapterDeletesAllEmptyDescendantsWithoutTouchingGrades(){
        long root=insert("knowledge_point","name,parent_id,created_by",tag+"empty",0,teacher);long child=insert("knowledge_point","name,parent_id,created_by",tag+"leaf",root,teacher);
        assertEquals(true,knowledgeDeletion.preview(root).get("canDelete"));assertEquals(2L,knowledgeDeletion.preview(root).get("nodeCount"));catalog.deleteKnowledge(root);
        assertEquals(0,jdbc.queryForObject("SELECT status FROM knowledge_point WHERE id=?",Integer.class,root));assertEquals(0,jdbc.queryForObject("SELECT status FROM knowledge_point WHERE id=?",Integer.class,child));assertTrue(exists("exam_record",record));
        assertThrows(BizException.class,()->catalog.requireLeaf(child));assertThrows(BizException.class,()->knowledgeDeletion.delete(root));
    }
    @Test void orphanLinksAndUnsupportedStatisticsDoNotBlockEmptyDeletion(){
        long empty=insert("knowledge_point","name,created_by",tag+"empty",teacher);insert("question_knowledge","question_id,knowledge_point_id",999999,empty);insert("student_knowledge_stat","student_id,knowledge_point_id,last_exam_id",student,empty,exam);
        Map<String,Object> p=knowledgeDeletion.preview(empty);assertEquals(true,p.get("canDelete"));assertEquals(1,p.get("staleLinks"));assertEquals(1,p.get("staleStatistics"));knowledgeDeletion.delete(empty);
        assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM question_knowledge WHERE knowledge_point_id=?",Long.class,empty));assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM student_knowledge_stat WHERE knowledge_point_id=?",Long.class,empty));assertTrue(exists("exam_record",record));
    }
    @Test void disabledAndTrashQuestionCountsExplainZeroAvailableAndBlockOrdinaryDelete(){
        jdbc.update("UPDATE question SET status=2 WHERE id=?",question);
        CatalogService.TreeNode node=catalog.knowledgeTree().stream().filter(k->k.getId()==knowledge).findFirst().get();assertEquals(0,node.getQuestionCount());assertEquals(1,node.getDisabledQuestionCount());assertEquals(1,node.getRelatedQuestionCount());
        assertEquals(1L,knowledgeDeletion.preview(knowledge).get("disabledQuestions"));assertThrows(BizException.class,()->knowledgeDeletion.delete(knowledge));
        jdbc.update("UPDATE question SET status=0 WHERE id=?",question);node=catalog.knowledgeTree().stream().filter(k->k.getId()==knowledge).findFirst().get();assertEquals(1,node.getTrashedQuestionCount());assertEquals(false,knowledgeDeletion.preview(knowledge).get("canDelete"));
    }
    @Test void historicalAnswersRemainProtectedEvenIfQuestionWasPreviouslyLost(){
        jdbc.update("DELETE FROM question WHERE id=?",question);Map<String,Object> p=knowledgeDeletion.preview(knowledge);assertEquals(0,p.get("actualQuestions"));assertEquals(1,p.get("historicalAnswers"));assertEquals(0,p.get("staleLinks"));assertEquals(1L,p.get("validStatistics"));assertEquals(false,p.get("canDelete"));assertThrows(BizException.class,()->knowledgeDeletion.delete(knowledge));
    }
    @Test void knowledgeCascadeDeletesMixedExamButPreservesUnrelatedQuestionsAndAccounts(){
        long other=insert("knowledge_point","name,created_by",tag+"other",1);long q=insert("question","category_id,primary_knowledge_point_id,question_type,content,created_by",other,other,"ESSAY",tag+"other",1);
        insert("exam_paper_question","paper_id,question_id,question_score,sort_no",paper,q,10,2);jdbc.update("UPDATE question SET status=2 WHERE id=?",question);
        Map<String,Object> p=preview("knowledge",knowledge);assertEquals(true,p.get("canExecute"));assertTrue(String.valueOf(p.get("policy")).contains("全部考生"));execute("knowledge",knowledge,p);
        assertFalse(exists("knowledge_point",knowledge));assertFalse(exists("question",question));assertFalse(exists("exam_paper",paper));assertFalse(exists("exam",exam));assertFalse(exists("exam_record",record));assertTrue(exists("question",q));assertTrue(exists("knowledge_point",other));assertTrue(exists("student",student));assertTrue(exists("school_class",klass));
    }
    @Test void teacherCanDeleteOwnEmptyBranchButNotAnotherOwnersBranch(){
        long root=insert("knowledge_point","name,created_by",tag+"own",teacher);as(teacher,"TEACHER");assertEquals(true,knowledgeDeletion.preview(root).get("canDelete"));knowledgeDeletion.delete(root);
        long foreign=insert("knowledge_point","name,created_by",tag+"foreign",1);assertEquals(false,knowledgeDeletion.preview(foreign).get("canDelete"));assertThrows(BizException.class,()->knowledgeDeletion.delete(foreign));assertThrows(BizException.class,()->preview("knowledge",foreign));
    }
    @Test void normalDeleteRechecksDependenciesAddedAfterPreview(){
        long root=insert("knowledge_point","name,created_by",tag+"empty",teacher);assertEquals(true,knowledgeDeletion.preview(root).get("canDelete"));insert("question","category_id,question_type,content,created_by",root,"ESSAY",tag+"new",teacher);
        assertThrows(BizException.class,()->knowledgeDeletion.delete(root));assertEquals(1,jdbc.queryForObject("SELECT status FROM knowledge_point WHERE id=?",Integer.class,root));
    }
    @Test void associatedQuestionViewIncludesSecondaryLegacyAndFixedQuestionsAtAllStatuses(){
        long root=insert("knowledge_point","name,created_by",tag+"view",teacher);long secondary=insert("question","category_id,question_type,content,created_by,status",999999,"ESSAY",tag+"secondary",teacher,2);insert("question_knowledge","question_id,knowledge_point_id",secondary,root);
        insert("question","category_id,source_type,question_type,content,created_by,status",root,"PAPER","ESSAY",tag+"fixed",teacher,0);
        assertEquals(2,questionService.page(1,10,null,null,null,null,null,-1,root).getTotal());assertEquals(1,questionService.page(1,10,null,null,null,null,null,2,root).getTotal());
    }
    @Test void nonzeroHistoricalStatsRemainProtectedAfterLegacyLinksWereLost(){
        long old=insert("knowledge_point","name,created_by",tag+"history",teacher);
        insert("student_knowledge_stat","student_id,knowledge_point_id,last_exam_id,question_count,got_score,full_score",student,old,exam,1,7,10);
        Map<String,Object> p=knowledgeDeletion.preview(old);assertEquals(false,p.get("canDelete"));assertEquals(1L,p.get("validStatistics"));assertEquals(0,p.get("staleStatistics"));assertThrows(BizException.class,()->knowledgeDeletion.delete(old));
    }
    void withIp(String ip){org.springframework.mock.web.MockHttpServletRequest request=new org.springframework.mock.web.MockHttpServletRequest();request.setRemoteAddr("10.244.89.2");request.addHeader("X-Real-IP",ip);org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(new org.springframework.web.context.request.ServletRequestAttributes(request));}
    @Test void centralAndBatchAuditWritersSaveRequestIp(){
        withIp("2001:db8::8");audit.log("IP normal "+tag,"unchanged");audit.logBatch(Collections.singletonList(new Object[]{1L,"admin","IP batch "+tag,"bounded detail"}));
        assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM sys_oper_log WHERE operation IN (?,?) AND client_ip=?",Long.class,"IP normal "+tag,"IP batch "+tag,"2001:db8:0:0:0:0:0:8"));
    }
    @Test void formerlyJdbcOnlyBusinessActionsIncludeClientIp(){
        withIp("192.0.2.8");com.exam.dto.UserBatchStatusRequest req=new com.exam.dto.UserBatchStatusRequest();req.setIds(Collections.singletonList(user));req.setStatus(0);statuses.update(req);
        long empty=insert("knowledge_point","name,created_by",tag+"ip-empty",1);knowledgeDeletion.delete(empty);
        assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM sys_oper_log WHERE operation IN ('批量停用账号','删除空章节/知识点分支') AND client_ip='192.0.2.8'",Long.class));
    }
    @Test void legacyRowsAndBackgroundActionsRemainNullWithoutInventedIp(){
        withIp("192.0.2.8");audit.log("IP context "+tag,"request");org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();audit.log("IP system "+tag,"background");jdbc.update("INSERT INTO sys_oper_log(operation) VALUES (?)","IP legacy "+tag);
        assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM sys_oper_log WHERE operation IN (?,?) AND client_ip IS NULL",Long.class,"IP system "+tag,"IP legacy "+tag));
    }
}
