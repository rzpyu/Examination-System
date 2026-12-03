package com.exam.service;

import com.exam.common.BizException;
import com.exam.dto.*;
import com.exam.entity.*;
import com.exam.mapper.ExamRecordMapper;
import com.exam.security.LoginUser;
import com.exam.util.ScoreCalculator;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:fill_manual;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","exam.jwt-secret=integration-test-secret-at-least-32-bytes-long","exam.bootstrap-admin-password=integration-admin-password","exam.demo-data=false","exam.timeout-scan-ms=600000","exam.away-scan-ms=600000","spring.profiles.active=h2"})
class FillManualReviewIntegrationTest {
    @Autowired JdbcTemplate db;
    @Autowired StudentExamService exams;
    @Autowired MarkingService marking;
    @Autowired ExamManageService manage;
    @Autowired ExamRecordMapper records;
    long teacher, uid, sid, cid, pid, eid, leaf;
    String tag;
    List<Long> questions;
    @BeforeEach void seed() {
        tag="fill_"+UUID.randomUUID().toString().substring(0,8); questions=new ArrayList<>();
        db.update("INSERT INTO sys_user(username,password,role,real_name) VALUES (?,'unused','TEACHER',?)",tag,tag);teacher=id("sys_user","username",tag);
        db.update("INSERT INTO sys_user(username,password,role,real_name) VALUES (?,'unused','STUDENT',?)",tag+"s",tag);uid=id("sys_user","username",tag+"s");
        db.update("INSERT INTO school_class(class_name,managed_by) VALUES (?,?)",tag,teacher);cid=id("school_class","class_name",tag);
        db.update("INSERT INTO student(user_id,student_no,name,phone,class_id) VALUES (?,?,?,'13800000001',?)",uid,tag,tag,cid);sid=id("student","student_no",tag);
        db.update("INSERT INTO knowledge_point(name,parent_id,created_by) VALUES (?,0,?)",tag,teacher);leaf=id("knowledge_point","name",tag);
        db.update("INSERT INTO exam_paper(paper_name,total_score,pass_score,question_count,created_by) VALUES (?,30,6,3,?)",tag,teacher);pid=id("exam_paper","paper_name",tag);
        db.update("INSERT INTO exam(exam_name,paper_id,start_time,end_time,duration_minutes,allow_submit_minutes,result_visible,answer_visible,anti_cheat_enabled,status,created_by) VALUES (?,?,?,?,30,0,1,1,1,'PUBLISHED',?)",tag,pid,LocalDateTime.now().minusMinutes(1),LocalDateTime.now().plusHours(1),teacher);eid=id("exam","exam_name",tag);
        db.update("INSERT INTO exam_class(exam_id,class_id) VALUES (?,?)",eid,cid);student();
    }
    @AfterEach void clear(){SecurityContextHolder.clearContext();}
    long id(String table,String field,String value){return db.queryForObject("SELECT id FROM "+table+" WHERE "+field+"=?",Long.class,value);}
    void as(long id,String role){LoginUser u=new LoginUser(id,"STUDENT".equals(role)?sid:null,tag,"unused",tag,role,true);SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(u,null,u.getAuthorities()));}
    void student(){as(uid,"STUDENT");} void teacher(){as(teacher,"TEACHER");}
    long add(String type,String reference){
        String content=tag+questions.size();
        db.update("INSERT INTO question(category_id,question_type,content,correct_answer,status,created_by) VALUES (1,?,?,?,1,?)",type,content,reference,teacher);
        long q=id("question","content",content);questions.add(q);
        db.update("INSERT INTO exam_paper_question(paper_id,question_id,question_score,sort_no) VALUES (?,?,10,?)",pid,q,questions.size());
        db.update("INSERT INTO question_knowledge(question_id,knowledge_point_id,weight) VALUES (?,?,1)",q,leaf);return q;
    }
    AnswerSaveRequest answer(long q,String value){AnswerSaveRequest r=new AnswerSaveRequest();r.setQuestionId(q);r.setStudentAnswer(value);return r;}
    long aid(long rid,long q){return db.queryForObject("SELECT id FROM exam_answer WHERE record_id=? AND question_id=?",Long.class,rid,q);}
    void mark(long rid,long q,String score){MarkingRequest r=new MarkingRequest();r.setScore(new BigDecimal(score));r.setComment("结合题意判断，答案顺序不影响内容");marking.mark(aid(rid,q),r);}
    void points(String score,BigDecimal got){assertEquals(0,new BigDecimal(score).compareTo(got));}
    long pending(long rid){return marking.list(eid,null).stream().filter(v->v.getRecord().getId()==rid).findFirst().get().getPendingEssay();}
    void marking(long rid){assertEquals("MARKING",records.selectById(rid).getRecordStatus());teacher();assertTrue(pending(rid)>0);}

    @Test void reorderedBlanksRequireTeacherAndAllowPartialCreditWithStatistics() {
        long q=add("FILL","rwx|ACL"),r=exams.start(eid).getRecordId();
        assertEquals(1,db.queryForObject("SELECT manual_review_required FROM exam_answer WHERE record_id=?",Integer.class,r));
        exams.submit(r,Collections.singletonList(answer(q,"ACL|rwx")));
        StudentExamService.ReviewVO hidden=exams.review(r);assertTrue(hidden.isMarking());assertFalse(hidden.isResultVisible());assertFalse(hidden.isAnswerVisible());assertNull(hidden.getQuestions().get(0).getScore());assertNull(hidden.getQuestions().get(0).getCorrectAnswer());
        assertNull(db.queryForObject("SELECT is_correct FROM exam_answer WHERE record_id=?",Integer.class,r));marking(r);
        mark(r,q,"7.5");assertEquals("FINISHED",records.selectById(r).getRecordStatus());points("0",records.selectById(r).getObjectiveScore());points("7.5",records.selectById(r).getSubjectiveScore());points("7.5",records.selectById(r).getTotalScore());
        points("7.5",db.queryForObject("SELECT got_score FROM student_knowledge_stat WHERE student_id=? AND knowledge_point_id=?",BigDecimal.class,sid,leaf));
        mark(r,q,"10");points("10",records.selectById(r).getTotalScore());assertEquals(0,pending(r));
        student();assertTrue(exams.review(r).isResultVisible());assertEquals("ACL|rwx",exams.review(r).getQuestions().get(0).getStudentAnswer());
    }
    @Test void exactMatchAndEmptyBlanksStillNeedManualReview() {
        long a=add("FILL","root"),b=add("FILL","sudo"),r=exams.start(eid).getRecordId();exams.submit(r,Collections.singletonList(answer(a,"root")));marking(r);assertEquals(2,pending(r));mark(r,a,"10");assertEquals("MARKING",records.selectById(r).getRecordStatus());mark(r,b,"0");points("10",records.selectById(r).getTotalScore());
    }
    @Test void mixedPaperWaitsForEveryManualQuestionAndPreservesObjectiveScore() {
        long f=add("FILL","a|b"),e=add("ESSAY","essay"),t=add("TERM","term"),c=add("COMMAND","ls -la"),r=exams.start(eid).getRecordId();
        exams.submit(r,Arrays.asList(answer(f,"b|a"),answer(e,"essay"),answer(t,"term"),answer(c,"ls -la")));marking(r);assertEquals(3,pending(r));points("10",records.selectById(r).getObjectiveScore());
        mark(r,f,"10");mark(r,e,"8");assertEquals("MARKING",records.selectById(r).getRecordStatus());mark(r,t,"5");points("33",records.selectById(r).getTotalScore());
        mark(r,f,"7.5");points("30.5",records.selectById(r).getTotalScore());points("10",records.selectById(r).getObjectiveScore());
    }
    @Test void timeoutAlsoRequiresFillMarking() {
        long q=add("FILL","a"),r=exams.start(eid).getRecordId();exams.saveAnswers(r,Collections.singletonList(answer(q,"a")));db.update("UPDATE exam_record SET deadline=? WHERE id=?",LocalDateTime.now().minusSeconds(1),r);exams.expireRecord(r);marking(r);assertEquals("AUTO",records.selectById(r).getSubmitType());
    }
    @Test void secondScreenSwitchAlsoRequiresFillMarking() {
        long q=add("FILL","a"),r=exams.start(eid).getRecordId();exams.saveAnswers(r,Collections.singletonList(answer(q,"a")));
        for(String id:Arrays.asList("first","second")){ExamEventRequest e=new ExamEventRequest();e.setEventId(id);e.setEventType("SCREEN_SWITCH");e.setHiddenSeconds(0);exams.event(r,e);}marking(r);assertEquals("CHEAT_LIMIT",records.selectById(r).getSubmitType());
    }
    @Test void teacherStopAlsoRequiresFillMarking() {
        add("FILL","a");long r=exams.start(eid).getRecordId();teacher();manage.stop(eid);marking(r);
    }
    @Test void legacySubmittedFillRemainsObjectiveWhileEssayRemarkNeverDoubleCountsIt() {
        long f=add("FILL","a"),e=add("ESSAY","e"),r=exams.start(eid).getRecordId();
        // Existing published history: fill 10 objective + essay 5 manual. No migration backfill.
        db.update("UPDATE exam_record SET record_status='FINISHED',objective_score=10,subjective_score=5,total_score=15,submit_time=? WHERE id=?",LocalDateTime.now(),r);
        db.update("UPDATE exam_answer SET manual_review_required=NULL,score=10,is_correct=1 WHERE record_id=? AND question_id=?",r,f);
        db.update("UPDATE exam_answer SET manual_review_required=NULL,score=5,marked_by=?,marked_at=? WHERE record_id=? AND question_id=?",teacher,LocalDateTime.now(),r,e);
        teacher();assertEquals(0,pending(r));assertThrows(BizException.class,()->mark(r,f,"0"));points("15",records.selectById(r).getTotalScore());mark(r,e,"8");points("18",records.selectById(r).getTotalScore());points("10",records.selectById(r).getObjectiveScore());
        assertNull(marking.detail(r).getAnswers().get(0).getManualReviewRequired());
    }
    @Test void legacyUnsubmittedFillAdoptsNewPolicyWhenSubmitted() {
        long q=add("FILL","a"),r=exams.start(eid).getRecordId();db.update("UPDATE exam_answer SET manual_review_required=NULL WHERE record_id=?",r);exams.submit(r,Collections.singletonList(answer(q,"a")));marking(r);assertEquals(1,db.queryForObject("SELECT manual_review_required FROM exam_answer WHERE record_id=?",Integer.class,r));
    }
    @Test void markingPermissionsStatusAndScoreBoundsRemainEnforced() {
        long q=add("FILL","a"),r=exams.start(eid).getRecordId();teacher();assertThrows(BizException.class,()->mark(r,q,"10"));student();exams.submit(r,Collections.singletonList(answer(q,"a")));as(1L,"TEACHER");assertEquals(403,assertThrows(BizException.class,()->mark(r,q,"10")).getCode());teacher();assertThrows(BizException.class,()->mark(r,q,"-1"));assertThrows(BizException.class,()->mark(r,q,"10.01"));assertEquals(1,pending(r));mark(r,q,"2.25");points("2.25",records.selectById(r).getTotalScore());
    }
    @Test void autoScoringRejectsManualTypesAndObjectiveOnlyStillFinishes() {
        assertThrows(IllegalArgumentException.class,()->ScoreCalculator.match("FILL","a","a"));assertTrue(ScoreCalculator.isSubjective("FILL"));
        long q=add("COMMAND","ls -la"),r=exams.start(eid).getRecordId();exams.submit(r,Collections.singletonList(answer(q,"ls -la")));assertEquals("FINISHED",records.selectById(r).getRecordStatus());points("10",records.selectById(r).getTotalScore());teacher();assertEquals(0,pending(r));
    }
}
