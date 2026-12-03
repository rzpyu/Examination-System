package com.exam.service;

import com.exam.dto.AnswerSaveRequest;
import com.exam.dto.ExamEventRequest;
import com.exam.dto.RegisterRequest;
import com.exam.entity.ExamRecord;
import com.exam.mapper.ExamRecordMapper;
import com.exam.security.LoginUser;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

/** Real H2 transactions exercise the same unique constraints and row-lock protocol used on MySQL. */
@SpringBootTest(properties={
        "spring.datasource.url=jdbc:h2:mem:online_exam_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
        "exam.jwt-secret=integration-test-secret-at-least-32-bytes-long",
        "exam.bootstrap-admin-password=integration-admin-password",
        "exam.demo-data=false", "exam.timeout-scan-ms=600000", "exam.away-scan-ms=600000", "spring.profiles.active=h2"})
@org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
class OnlineExamIntegrationTest {
    @Autowired StudentExamService exams;
    @Autowired ExamRecordMapper records;
    @Autowired JdbcTemplate jdbc;
    @Autowired AuthService auth;
    @Autowired ExamManageService manage;
    @Autowired ExamTimeoutScheduler timeout;
    @Autowired ScreenAwayScheduler awayScheduler;
    @Autowired org.springframework.test.web.servlet.MockMvc http;
    @Autowired com.fasterxml.jackson.databind.ObjectMapper json;
    @Autowired com.exam.security.JwtUtil tokenFactory;
    @Autowired ResourceLifecycleService lifecycle;
    @Autowired AccountRetirementService retirement;
    @Autowired PaperService paperService;
    @org.junit.jupiter.api.io.TempDir java.nio.file.Path lifecycleBackups;
    long sid, uid, eid, qid, cid;
    @Autowired SchoolClassService schoolClasses;
    @Autowired AccountService accounts;
    @Autowired AnalysisService analysis;
    LoginUser student;

    @BeforeEach void seed() {
        org.springframework.test.util.ReflectionTestUtils.setField(lifecycle,"backupDirectory",lifecycleBackups.toString());
        String suffix=UUID.randomUUID().toString().replace("-","").substring(0,12);
        jdbc.update("INSERT INTO school_class(class_name,status) VALUES (?,1)","Class "+suffix);
        cid=jdbc.queryForObject("SELECT id FROM school_class WHERE class_name=?",Long.class,"Class "+suffix);
        RegisterRequest req=new RegisterRequest(); req.setClassId(cid); req.setPhone("13800000001"); req.setUsername("s"+suffix); req.setStudentNo("n"+suffix);
        req.setRealName("Test Student"); req.setPassword("testing-password");
        com.exam.dto.LoginVO user=auth.register(req); sid=user.getStudentId(); uid=user.getUserId();
        student=new LoginUser(uid,sid,user.getUsername(),"unused","Test Student","STUDENT",true); as(student);
        jdbc.update("INSERT INTO question(category_id,question_type,content,correct_answer,status,created_by) VALUES (1,'SINGLE',?,'A',1,1)",suffix);
        qid=jdbc.queryForObject("SELECT id FROM question WHERE content=?",Long.class,suffix);
        jdbc.update("INSERT INTO question_option(question_id,option_key,option_content,is_correct) VALUES (?,'A','Correct option',1)",qid);
        jdbc.update("INSERT INTO exam_paper(paper_name,total_score,pass_score,question_count,status,created_by) VALUES (?,10,6,1,1,1)",suffix);
        long pid=jdbc.queryForObject("SELECT id FROM exam_paper WHERE paper_name=?",Long.class,suffix);
        jdbc.update("INSERT INTO exam_paper_question(paper_id,question_id,question_score,sort_no) VALUES (?,?,10,1)",pid,qid);
        jdbc.update("INSERT INTO exam(exam_name,paper_id,start_time,end_time,duration_minutes,allow_submit_minutes,result_visible,answer_visible,anti_cheat_enabled,max_switch_count,switch_grace_seconds,status,created_by) VALUES (?,?,?,?,30,0,0,0,1,1,2,'PUBLISHED',1)",suffix,pid,LocalDateTime.now().minusMinutes(1),LocalDateTime.now().plusMinutes(20));
        eid=jdbc.queryForObject("SELECT id FROM exam WHERE exam_name=?",Long.class,suffix);
        jdbc.update("INSERT INTO exam_class(exam_id,class_id) VALUES (?,?)",eid,cid);
    }
    @AfterEach void clearIdentity() { SecurityContextHolder.clearContext(); }
    @Test void auditRegionReadEnrichmentLeavesHistoricalFieldsUntouched() throws Exception {
        String marker="region-"+UUID.randomUUID();
        jdbc.update("INSERT INTO sys_oper_log(username,operation,detail,client_ip) VALUES ('admin',?,'original',NULL),('admin',?,'original','192.168.1.126'),('admin',?,'original','113.92.157.29'),('admin',?,'original','240e:3b7:3272:d8d0:db09:c067:8d59:539e')",marker,marker,marker,marker);
        String before=jdbc.queryForList("SELECT * FROM sys_oper_log WHERE operation=? ORDER BY id",marker).toString();
        String response=http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/logs?size=200").header("Authorization","Bearer "+tokenFactory.createToken(1L,"admin","ADMIN",jdbc.queryForObject("SELECT password FROM sys_user WHERE id=1",String.class))))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        com.fasterxml.jackson.databind.JsonNode rows=json.readTree(response).path("data").path("records");
        List<String> types=new ArrayList<>();
        for(com.fasterxml.jackson.databind.JsonNode row:rows) if(marker.equals(row.path("operation").asText())) {types.add(row.path("clientRegionType").asText());if("PUBLIC".equals(row.path("clientRegionType").asText())) assertTrue(row.path("clientRegion").asText().contains("深圳市"));}
        assertEquals(Arrays.asList("PUBLIC","PUBLIC","PRIVATE","MISSING"),types);
        assertEquals(before,jdbc.queryForList("SELECT * FROM sys_oper_log WHERE operation=? ORDER BY id",marker).toString());
    }
    @Test void successfulAndFailedHttpLoginsRecordClientIpAndIgnoreSpoofing() throws Exception {
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/auth/login").with(r->{r.setRemoteAddr("198.51.100.12");return r;}).header("X-Real-IP","203.0.113.99").contentType("application/json").content("{\"username\":\"admin\",\"password\":\"integration-admin-password\"}"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
        assertEquals("198.51.100.12",jdbc.queryForObject("SELECT client_ip FROM sys_oper_log WHERE operation='登录成功' AND username='admin' ORDER BY id DESC LIMIT 1",String.class));
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/auth/login").with(r->{r.setRemoteAddr("10.244.89.2");return r;}).header("X-Real-IP","2001:db8::8").contentType("application/json").content("{\"username\":\"admin\",\"password\":\"incorrect-password\"}"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnauthorized());
        assertEquals("2001:db8:0:0:0:0:0:8",jdbc.queryForObject("SELECT client_ip FROM sys_oper_log WHERE operation='登录失败' AND username='admin' ORDER BY id DESC LIMIT 1",String.class));
    }
    static void as(LoginUser user) { SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user,null,user.getAuthorities())); }
    AnswerSaveRequest answer(String value) { AnswerSaveRequest req=new AnswerSaveRequest(); req.setQuestionId(qid); req.setStudentAnswer(value); return req; }
    ExamEventRequest event(String id,int seconds) { ExamEventRequest req=new ExamEventRequest(); req.setEventId(id); req.setEventType("SCREEN_SWITCH"); req.setHiddenSeconds(seconds); return req; }

    @Test void firstSwitchWarnsAndSecondDistinctEpisodeSubmitsRegardlessOfLegacyPolicy() {
        jdbc.update("UPDATE exam SET max_switch_count=99,switch_grace_seconds=60 WHERE id=?",eid);
        long rid=exams.start(eid).getRecordId();
        StudentExamService.TakeVO first=exams.event(rid,event("first",0));
        assertEquals(1,first.getSwitchCount()); assertEquals("ANSWERING",first.getRecordStatus());
        assertEquals(1,exams.event(rid,event("first",99)).getSwitchCount());
        exams.saveAnswers(rid,Collections.singletonList(answer("A")));
        StudentExamService.TakeVO second=exams.event(rid,event("second",0));
        assertEquals(2,second.getSwitchCount());assertEquals("FINISHED",second.getRecordStatus());assertEquals("CHEAT_LIMIT",second.getSubmitType());
        assertEquals(2,exams.event(rid,event("second",99)).getSwitchCount());
        assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM exam_event WHERE record_id=?",Long.class,rid));
        assertThrows(com.exam.common.BizException.class,()->exams.saveAnswers(rid,Collections.singletonList(answer("B"))));
    }

    @Test void timeoutCommitsWithoutBrowserAndCannotAcceptLateAnswers() {
        long rid=exams.start(eid).getRecordId();
        exams.saveAnswers(rid,Collections.singletonList(answer("A")));
        jdbc.update("UPDATE exam_record SET deadline=? WHERE id=?",LocalDateTime.now().minusSeconds(2),rid);
        timeout.scan();
        ExamRecord record=records.selectById(rid);
        assertEquals("FINISHED",record.getRecordStatus()); assertEquals("AUTO",record.getSubmitType());
        assertEquals(0,BigDecimal.TEN.compareTo(record.getTotalScore()));
        exams.submit(rid,Collections.singletonList(answer("B")));
        assertEquals("A",jdbc.queryForObject("SELECT student_answer FROM exam_answer WHERE record_id=?",String.class,rid));
    }

    @Test void expiredSaveAutoSubmitsWithoutRollingBackTransaction() {
        long rid=exams.start(eid).getRecordId();
        jdbc.update("UPDATE exam SET allow_submit_minutes=20 WHERE id=?",eid);
        jdbc.update("UPDATE exam_record SET deadline=? WHERE id=?",LocalDateTime.now().minusSeconds(2),rid);
        exams.saveAnswers(rid,Collections.singletonList(answer("A")));
        assertEquals("AUTO",records.selectById(rid).getSubmitType());
        assertNull(jdbc.queryForObject("SELECT student_answer FROM exam_answer WHERE record_id=?",String.class,rid));
    }

    @Test void simultaneousSubmissionsScoreOnceAndDoNotMutateFinalAnswers() throws Exception {
        long rid=exams.start(eid).getRecordId();
        ExecutorService pool=Executors.newFixedThreadPool(2);
        CountDownLatch ready=new CountDownLatch(2), go=new CountDownLatch(1);
        List<Future<?>> futures=new ArrayList<>();
        for(int i=0;i<2;i++) futures.add(pool.submit(()->{
            as(student); ready.countDown();
            try { go.await(); exams.submit(rid,Collections.singletonList(answer("A"))); }
            catch(InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException(e); }
            finally { SecurityContextHolder.clearContext(); }
        }));
        assertTrue(ready.await(5,TimeUnit.SECONDS)); go.countDown();
        try { for(Future<?> f:futures) f.get(15,TimeUnit.SECONDS); } finally { pool.shutdownNow(); }
        assertEquals("FINISHED",records.selectById(rid).getRecordStatus());
        assertEquals(0,BigDecimal.TEN.compareTo(records.selectById(rid).getTotalScore()));
        assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM exam_record WHERE exam_id=? AND student_id=?",Long.class,eid,sid));
    }

    @Test void unpublishedResultsAndCorrectOptionsStayPrivateAndTeacherCannotInspectOtherExam() {
        long rid=exams.start(eid).getRecordId();
        assertFalse(exams.questions(rid).getQuestions().get(0).getOptions().get(0).containsKey("isCorrect"));
        exams.submit(rid,Collections.singletonList(answer("A")));
        StudentExamService.ReviewVO review=exams.review(rid);
        assertFalse(review.isResultVisible()); assertNull(review.getRecord().getTotalScore());
        assertNull(review.getRecord().getObjectiveScore()); assertNull(review.getQuestions().get(0).getScore());
        assertNull(review.getQuestions().get(0).getCorrectAnswer());
        assertFalse(review.getQuestions().get(0).getOptions().get(0).containsKey("isCorrect"));
        as(new LoginUser(98765L,null,"another-teacher","unused","Other","TEACHER",true));
        assertThrows(com.exam.common.BizException.class,()->manage.monitor(eid));
        assertThrows(com.exam.common.BizException.class,()->manage.stop(eid));
    }

    @Test void publicRegistrationDoesNotCreateAnAdministratorAndDuplicatesRollback() {
        assertEquals("STUDENT",jdbc.queryForObject("SELECT role FROM sys_user WHERE id=?",String.class,uid));
        long before=jdbc.queryForObject("SELECT COUNT(*) FROM sys_user",Long.class);
        RegisterRequest duplicate=new RegisterRequest(); duplicate.setUsername("other"+UUID.randomUUID().toString().substring(0,6));
        duplicate.setStudentNo(jdbc.queryForObject("SELECT student_no FROM student WHERE id=?",String.class,sid));
        duplicate.setPassword("testing-password"); duplicate.setRealName("Duplicate");
        assertThrows(com.exam.common.BizException.class,()->auth.register(duplicate));
        assertEquals(before,jdbc.queryForObject("SELECT COUNT(*) FROM sys_user",Long.class));
    }

    @Test void logoutDisabledAccountsAndPasswordResetInvalidatePreviouslyIssuedTokens() throws Exception {
        com.exam.dto.LoginRequest req=new com.exam.dto.LoginRequest(); req.setUsername(student.getUsername()); req.setPassword("testing-password");
        String token=auth.login(req).getToken();
        SecurityContextHolder.clearContext();
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/auth/me").header("Authorization","Bearer "+token))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/auth/logout").header("Authorization","Bearer "+token))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/auth/me").header("Authorization","Bearer "+token))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnauthorized());
        token=auth.login(req).getToken();
        jdbc.update("UPDATE sys_user SET status=0 WHERE id=?",uid);
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/auth/me").header("Authorization","Bearer "+token))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnauthorized());
        assertThrows(org.springframework.security.authentication.DisabledException.class,()->auth.login(req));
        jdbc.update("UPDATE sys_user SET status=1,password=? WHERE id=?",new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder().encode("changed-password"),uid);
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/auth/me").header("Authorization","Bearer "+token))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnauthorized());
    }

    @Test void registrationValidationAndRoleEscalationAreEnforcedAtTheHttpBoundary() throws Exception {
        SecurityContextHolder.clearContext();
        String name="web"+UUID.randomUUID().toString().replace("-","").substring(0,10);
        Map<String,Object> body=new HashMap<>(); body.put("username",name); body.put("studentNo",name); body.put("password","valid-password"); body.put("realName","Web Student"); body.put("role","ADMIN"); body.put("classId",cid); body.put("phone","13800000002");
        String response=http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/auth/register")
                .contentType("application/json").content(json.writeValueAsBytes(body)))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk()).andReturn().getResponse().getContentAsString();
        assertEquals("STUDENT",json.readTree(response).path("data").path("role").asText());
        body.put("password","123"); body.put("username",name+"x"); body.put("studentNo",name+"x");
        response=http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/auth/register")
                .contentType("application/json").content(json.writeValueAsBytes(body))).andReturn().getResponse().getContentAsString();
        assertNotEquals(0,json.readTree(response).path("code").asInt());
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/auth/me").header("Authorization","Bearer broken-token"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnauthorized());
    }

    private com.exam.dto.LoginVO registerIn(Long classId, String name) {
        String suffix=UUID.randomUUID().toString().replace("-", "").substring(0,12);
        RegisterRequest req=new RegisterRequest(); req.setUsername("s"+suffix); req.setStudentNo("n"+suffix);
        req.setRealName(name); req.setPassword("testing-password"); req.setClassId(classId); req.setPhone("13900000001");
        return auth.register(req);
    }
    private void admin() { as(new LoginUser(1L,null,"admin","unused","Admin","ADMIN",true)); }

    @Test void classMembersIncludingLateRegistrationsCanStartButOtherClassesCannot() {
        assertTrue(exams.myExams().stream().anyMatch(e->e.getExamId()==eid));
        com.exam.dto.LoginVO late=registerIn(cid,"Late Student");
        as(new LoginUser(late.getUserId(),late.getStudentId(),late.getUsername(),"unused","Late Student","STUDENT",true));
        assertTrue(exams.myExams().stream().anyMatch(e->e.getExamId()==eid));
        assertNotNull(exams.start(eid).getRecordId());
        jdbc.update("INSERT INTO school_class(class_name,status) VALUES (?,1)","Outside "+eid);
        Long outsideClass=jdbc.queryForObject("SELECT id FROM school_class WHERE class_name=?",Long.class,"Outside "+eid);
        com.exam.dto.LoginVO outsider=registerIn(outsideClass,"Outside Student");
        as(new LoginUser(outsider.getUserId(),outsider.getStudentId(),outsider.getUsername(),"unused","Outside Student","STUDENT",true));
        assertFalse(exams.myExams().stream().anyMatch(e->e.getExamId()==eid));
        assertThrows(com.exam.common.BizException.class,()->exams.start(eid));
        admin(); assertEquals(2,manage.monitor(eid).size());
        assertEquals(2,analysis.examStatistics(eid).get("assigned"));
    }

    @Test void startedPaperKeepsNameNumberPhoneAndClassWhenStudentIsEditedOrTransferred() {
        StudentExamService.TakeVO take=exams.start(eid); Long rid=take.getRecordId();
        assertEquals("Test Student",take.getStudentName()); assertEquals("13800000001",take.getPhone());
        String oldNo=take.getStudentNo(), oldClass=take.getClassName();
        jdbc.update("INSERT INTO school_class(class_name,status) VALUES (?,1)","Transfer "+eid);
        Long transfer=jdbc.queryForObject("SELECT id FROM school_class WHERE class_name=?",Long.class,"Transfer "+eid);
        admin();
        com.exam.dto.StudentSaveRequest req=new com.exam.dto.StudentSaveRequest(); req.setId(sid); req.setStudentNo("changed"+sid); req.setName("Changed Name"); req.setPhone("13900000002"); req.setClassId(transfer);
        accounts.saveStudent(req);
        assertEquals(1,manage.monitor(eid).size());
        assertEquals("Test Student",manage.monitor(eid).get(0).getName());
        as(student);
        assertTrue(exams.myExams().stream().anyMatch(e->e.getExamId()==eid));
        assertEquals(rid,exams.start(eid).getRecordId());
        assertEquals(oldNo,exams.questions(rid).getStudentNo());
        assertEquals("13800000001",exams.questions(rid).getPhone());
        exams.submit(rid,Collections.singletonList(answer("A")));
        assertEquals(oldClass,exams.review(rid).getRecord().getStudentClassName());
        assertEquals("Test Student",exams.review(rid).getRecord().getStudentName());
        admin();
        Map<String,Object> stats=analysis.examStatistics(eid);
        assertEquals(1,stats.get("assigned")); assertEquals(0L,stats.get("absent"));
        assertEquals(oldNo,((List<Map<String,Object>>)stats.get("students")).get(0).get("studentNo"));
    }

    @Test void classConfigurationIsRequiredAndClassFiltersOnlyReturnMembers() {
        admin();
        com.exam.dto.ExamSaveRequest req=new com.exam.dto.ExamSaveRequest(); req.setExamName("Class exam");
        req.setPaperId(jdbc.queryForObject("SELECT paper_id FROM exam WHERE id=?",Long.class,eid));
        req.setStartTime(LocalDateTime.now().minusMinutes(1)); req.setEndTime(LocalDateTime.now().plusHours(1)); req.setDurationMinutes(30);
        req.setStudentIds(Collections.singletonList(sid));
        assertThrows(com.exam.common.BizException.class,()->manage.save(req));
        req.setClassIds(Arrays.asList(cid,cid)); req.setAntiCheatEnabled(1); req.setMaxSwitchCount(12); req.setSwitchGraceSeconds(30); Long created=manage.save(req); manage.publish(created);
        assertEquals(1,manage.detail(created).getExam().getMaxSwitchCount());
        assertEquals(0,manage.detail(created).getExam().getSwitchGraceSeconds());
        assertEquals(Collections.singletonList(cid),manage.detail(created).getClassIds());
        assertEquals(1L,accounts.pageStudents(1,10,null,null,cid).getTotal());
        assertEquals(1L,accounts.pageUsers(1,10,null,"STUDENT",cid).getTotal());
        assertEquals(0L,accounts.pageUsers(1,10,null,null,Long.MAX_VALUE).getTotal());
        assertEquals(1L,manage.detail(created).getStudentCount());
    }

    @Test void classRenameUpdatesProfilesButDoesNotRewriteStartedIdentityAndCannotDisableOccupiedClass() {
        Long rid=exams.start(eid).getRecordId(); String old=exams.questions(rid).getClassName();
        admin();
        com.exam.entity.SchoolClass c=new com.exam.entity.SchoolClass(); c.setId(cid); c.setClassName("Renamed "+eid); c.setStatus(1); schoolClasses.save(c);
        assertEquals("Renamed "+eid,jdbc.queryForObject("SELECT class_name FROM student WHERE id=?",String.class,sid));
        c.setStatus(0); assertThrows(com.exam.common.BizException.class,()->schoolClasses.save(c));
        as(student); assertEquals(old,exams.questions(rid).getClassName());
    }

    @Test void legacyIndividualAssignmentDoesNotExpandToOtherStudentsInSameClass() {
        jdbc.update("DELETE FROM exam_class WHERE exam_id=?",eid);
        jdbc.update("INSERT INTO exam_student(exam_id,student_id) VALUES (?,?)",eid,sid);
        assertNotNull(exams.start(eid).getRecordId());
        com.exam.dto.LoginVO peer=registerIn(cid,"Legacy Peer");
        as(new LoginUser(peer.getUserId(),peer.getStudentId(),peer.getUsername(),"unused","Legacy Peer","STUDENT",true));
        assertThrows(com.exam.common.BizException.class,()->exams.start(eid));
    }

    @Test void missingClassInvalidClassAndMissingPhoneCannotRegisterOrCreateOrphanUsers() throws Exception {
        admin(); long before=jdbc.queryForObject("SELECT COUNT(*) FROM sys_user",Long.class);
        RegisterRequest req=new RegisterRequest(); req.setUsername("missing"+eid); req.setStudentNo("missing"+eid); req.setRealName("Invalid"); req.setPassword("testing-password"); req.setPhone("13800000001");
        assertThrows(com.exam.common.BizException.class,()->auth.register(req));
        req.setClassId(Long.MAX_VALUE); assertThrows(com.exam.common.BizException.class,()->auth.register(req));
        req.setClassId(cid); req.setPhone("bad"); assertThrows(com.exam.common.BizException.class,()->auth.register(req));
        assertEquals(before,jdbc.queryForObject("SELECT COUNT(*) FROM sys_user",Long.class));
        SecurityContextHolder.clearContext();
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/auth/classes")).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/classes")).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnauthorized());
    }

    private ExamEventRequest phase(String id,String type,int seconds) {
        ExamEventRequest req=event(id,seconds); req.setEventType(type); return req;
    }
    @Test void leaveIsReportedImmediatelyAndServerCountsWithoutAnotherBrowserRequest() {
        long rid=exams.start(eid).getRecordId();
        assertEquals("ANSWERING",exams.event(rid,phase("away-live","SCREEN_LEAVE",0)).getRecordStatus());
        jdbc.update("UPDATE exam_event SET created_at=? WHERE record_id=?",LocalDateTime.now().minusSeconds(3),rid);
        awayScheduler.scan();
        assertEquals(1,records.selectById(rid).getSwitchCount());
        StudentExamService.TakeVO result=exams.event(rid,phase("away-live","SCREEN_RETURN",8));
        assertEquals(1,result.getSwitchCount()); assertTrue(result.getCountedEventIds().contains("away-live"));
        assertNull(result.getQuestions());
        assertEquals(8,jdbc.queryForObject("SELECT hidden_seconds FROM exam_event WHERE record_id=?",Integer.class,rid));
        assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM exam_event WHERE record_id=?",Long.class,rid));
    }
    @Test void shortLeaveCountsOneWarningAndReorderedPhasesNeverDoubleCount() {
        long rid=exams.start(eid).getRecordId();
        exams.event(rid,phase("short-live","SCREEN_LEAVE",0));
        assertEquals(1,exams.event(rid,phase("short-live","SCREEN_RETURN",0)).getSwitchCount());
        jdbc.update("UPDATE exam_event SET created_at=? WHERE record_id=?",LocalDateTime.now().minusSeconds(10),rid);
        exams.event(rid,phase("short-live","SCREEN_LEAVE",0)); awayScheduler.scan();
        assertEquals(1,records.selectById(rid).getSwitchCount());
        assertEquals(1,exams.event(rid,phase("short-live","SCREEN_RETURN",99)).getSwitchCount());
        assertEquals("SCREEN_SWITCH",jdbc.queryForObject("SELECT event_type FROM exam_event WHERE record_id=?",String.class,rid));
    }
    @Test void returnBeforeLeaveOrPhaseRetryOnlyCountsOnce() {
        long rid=exams.start(eid).getRecordId();
        assertEquals(1,exams.event(rid,phase("reordered","SCREEN_RETURN",3)).getSwitchCount());
        assertEquals(1,exams.event(rid,phase("reordered","SCREEN_LEAVE",0)).getSwitchCount());
        assertEquals(1,exams.event(rid,event("reordered",3)).getSwitchCount());
        assertEquals(1,exams.event(rid,phase("reordered","SCREEN_RETURN",4)).getSwitchCount());
    }
    @Test void serverForcesSubmissionWithBundledLatestAnswersAndAcceptsFinalAuditDuration() {
        long rid=exams.start(eid).getRecordId(); jdbc.update("UPDATE exam SET max_switch_count=0 WHERE id=?",eid);
        ExamEventRequest req=phase("force-away","SCREEN_LEAVE",0); AnswerSaveRequest saved=answer("A"); saved.setFlagged(1); req.setAnswers(Collections.singletonList(saved));
        exams.event(rid,req);
        exams.event(rid,phase("second-force","SCREEN_LEAVE",0));
        jdbc.update("UPDATE exam_event SET created_at=? WHERE record_id=?",LocalDateTime.now().minusSeconds(3),rid);
        awayScheduler.scan();
        ExamRecord finalRecord=records.selectById(rid);
        assertEquals("CHEAT_LIMIT",finalRecord.getSubmitType()); assertEquals("FINISHED",finalRecord.getRecordStatus());
        assertEquals(0,BigDecimal.TEN.compareTo(finalRecord.getTotalScore()));
        assertEquals(1,jdbc.queryForObject("SELECT flagged FROM exam_answer WHERE record_id=?",Integer.class,rid));
        assertEquals(2,exams.event(rid,phase("force-away","SCREEN_RETURN",9)).getSwitchCount());
        assertEquals(9,jdbc.queryForObject("SELECT hidden_seconds FROM exam_event WHERE record_id=? AND event_id='force-away'",Integer.class,rid));
    }
    @Test void duplicateLeaveRetryDoesNotOverwriteNewerAnswers() {
        jdbc.update("UPDATE exam SET anti_cheat_enabled=0 WHERE id=?",eid);
        long rid=exams.start(eid).getRecordId();
        ExamEventRequest req=phase("retry-answers","SCREEN_LEAVE",0); req.setAnswers(Collections.singletonList(answer("A")));
        exams.event(rid,req); exams.saveAnswers(rid,Collections.singletonList(answer("B"))); exams.event(rid,req);
        assertEquals("B",jdbc.queryForObject("SELECT student_answer FROM exam_answer WHERE record_id=?",String.class,rid));
    }
    @Test void monitoringDisabledDoesNotSubmitOnLeave() {
        jdbc.update("UPDATE exam SET anti_cheat_enabled=0 WHERE id=?",eid);
        long rid=exams.start(eid).getRecordId();
        StudentExamService.TakeVO result=exams.event(rid,phase("disabled","SCREEN_LEAVE",0));
        assertEquals("ANSWERING",result.getRecordStatus()); assertEquals(0,result.getSwitchCount());
        exams.submit(rid,Collections.singletonList(answer("A")));
    }
    @Autowired DeletionWorkflowService deletionWorkflow;
    @Test void examArchiveIsReversiblePreservesRecordsAndRejectsLiveExams() {
        admin();assertThrows(com.exam.common.BizException.class,()->manage.archive(eid));
        as(student);long rid=exams.start(eid).getRecordId();exams.submit(rid,Collections.singletonList(answer("A")));admin();manage.stop(eid);
        manage.archive(eid);assertEquals("ARCHIVED",manage.detail(eid).getRuntimeStatus());
        assertFalse(manage.page(1,1000,null,null).getRecords().stream().anyMatch(e->e.getExam().getId()==eid));
        assertTrue(manage.page(1,1000,null,"ARCHIVED").getRecords().stream().anyMatch(e->e.getExam().getId()==eid));
        assertEquals("A",jdbc.queryForObject("SELECT student_answer FROM exam_answer WHERE record_id=?",String.class,rid));
        assertThrows(com.exam.common.BizException.class,()->manage.unpublish(eid));
        as(student);assertFalse(exams.myExams().stream().anyMatch(e->e.getExamId()==eid));
        admin();manage.restore(eid);assertEquals("FINISHED",manage.detail(eid).getRuntimeStatus());
        assertEquals("FINISHED",records.selectById(rid).getRecordStatus());
    }
    @Test void registrationPolicyDisablesPublicClassEnumerationAndRegistration() throws Exception {
        com.exam.controller.AuthController controller=http.getDispatcherServlet().getWebApplicationContext().getBean(com.exam.controller.AuthController.class);
        com.exam.controller.SchoolClassController classes=http.getDispatcherServlet().getWebApplicationContext().getBean(com.exam.controller.SchoolClassController.class);
        org.springframework.test.util.ReflectionTestUtils.setField(controller,"registrationEnabled",false);org.springframework.test.util.ReflectionTestUtils.setField(classes,"registrationEnabled",false);
        SecurityContextHolder.clearContext();
        try {
            http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/auth/classes")).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
            String body="{\"username\":\"policyUser\",\"studentNo\":\"policyUser\",\"realName\":\"Student\",\"phone\":\"13800000001\",\"classId\":"+cid+",\"password\":\"testing-password\"}";
            http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/auth/register").contentType("application/json").content(body)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
        } finally {org.springframework.test.util.ReflectionTestUtils.setField(controller,"registrationEnabled",true);org.springframework.test.util.ReflectionTestUtils.setField(classes,"registrationEnabled",true);}
    }
    @Autowired StudentTransferService transfers;
    @Autowired com.exam.security.LoginRateLimiter loginLimiter;
    @Test void deletionPreviewAndPartialExecutionExposeEveryRowAndPreserveProtectedHistory() {
        admin();long teacher=unusedTeacher();
        com.exam.dto.BatchDeleteRequest req=selection(teacher,uid,999999999L,teacher);
        DeletionWorkflowService.Report preview=deletionWorkflow.preview("users",req);
        assertEquals(3,preview.getSelectedCount());assertEquals(2,preview.getEligibleCount());assertEquals(0,preview.getBlockedCount());assertEquals(1,preview.getSkippedCount());
        assertTrue(preview.getItems().stream().filter(i->i.getId().equals(uid)).findFirst().get().getDependencies().containsKey("班级考试关联"));
        DeletionWorkflowService.Report result=deletionWorkflow.execute("users",req);
        assertEquals(2,result.getDeletedCount());assertEquals(0,result.getBlockedCount());assertEquals(1,result.getSkippedCount());
        assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM sys_user WHERE id=?",Long.class,uid));
        assertEquals(1,deletionWorkflow.execute("users",req).getSkippedCount());
        assertTrue(jdbc.queryForObject("SELECT COUNT(*) FROM sys_oper_log WHERE operation='批量删除结果' AND detail LIKE ?",Long.class,"%"+result.getBatchId()+"%")>0);
    }
    @Test void deletionRechecksDependenciesAfterPreviewAndDoesNotTruncateProtectedRows() {
        admin();long teacher=unusedTeacher();assertEquals(1,deletionWorkflow.preview("users",selection(teacher)).getEligibleCount());
        jdbc.update("INSERT INTO knowledge_point(name,created_by) VALUES ('New dependency',?)",teacher);
        assertEquals(1,deletionWorkflow.execute("users",selection(teacher)).getDeletedCount());assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM knowledge_point WHERE created_by=?",Long.class,teacher));
        Long[] ids=new Long[12];for(int i=0;i<12;i++){ids[i]=unusedClass();jdbc.update("INSERT INTO exam_class(exam_id,class_id) VALUES (?,?)",eid,ids[i]);}
        assertEquals(12,deletionWorkflow.preview("classes",selection(ids)).getItems().size());
        assertEquals(12,deletionWorkflow.preview("classes",selection(ids)).getBlockedCount());
        assertThrows(com.exam.common.BizException.class,()->deletionWorkflow.preview("users",selection()));
        as(student);assertThrows(com.exam.common.BizException.class,()->deletionWorkflow.preview("classes",selection(cid)));
    }
    @Test void maximumBatchStoresBoundedPerItemAuditsInsteadOfOneOversizedTextValue() {
        admin();List<Long> ids=new ArrayList<>();
        for(int i=0;i<200;i++){String name="大批次审计"+UUID.randomUUID();jdbc.update("INSERT INTO school_class(class_name,status) VALUES (?,1)",name);ids.add(jdbc.queryForObject("SELECT id FROM school_class WHERE class_name=?",Long.class,name));}
        com.exam.dto.BatchDeleteRequest req=new com.exam.dto.BatchDeleteRequest();req.setIds(ids);
        DeletionWorkflowService.Report result=deletionWorkflow.execute("classes",req);assertEquals(200,result.getDeletedCount());
        assertEquals(200L,jdbc.queryForObject("SELECT COUNT(*) FROM sys_oper_log WHERE operation='批量删除逐项' AND detail LIKE ?",Long.class,"%"+result.getBatchId()+"%"));
        assertTrue(jdbc.queryForObject("SELECT MAX(CHAR_LENGTH(detail)) FROM sys_oper_log WHERE detail LIKE ?",Long.class,"%"+result.getBatchId()+"%")<2000);
    }
    @Test void studentBatchStatusAndTransferKeepExamSnapshotsAndRollbackInvalidBatches() {
        as(student);long rid=exams.start(eid).getRecordId();String snapshot=records.selectById(rid).getStudentClassName();admin();long target=unusedClass();
        StudentTransferService.Request req=new StudentTransferService.Request();req.setIds(Arrays.asList(sid,999999999L));req.setClassId(target);
        assertThrows(com.exam.common.BizException.class,()->transfers.transfer(req));assertEquals(cid,jdbc.queryForObject("SELECT class_id FROM student WHERE id=?",Long.class,sid));
        req.setIds(Collections.singletonList(sid));assertEquals(1,transfers.transfer(req).get("changedCount"));assertEquals(snapshot,records.selectById(rid).getStudentClassName());
        long teacher=unusedTeacher();jdbc.update("UPDATE school_class SET managed_by=? WHERE id=?",teacher,target);as(new LoginUser(teacher,null,"teacher","unused","Teacher","TEACHER",true));
        assertEquals(1,batchStatus.updateStudents(statusRequest(0,sid)).getChangedCount());
        assertEquals(0,jdbc.queryForObject("SELECT status FROM sys_user WHERE id=?",Integer.class,uid));
        assertThrows(com.exam.common.BizException.class,()->batchStatus.update(statusRequest(0,teacher)));
        batchStatus.updateStudents(statusRequest(1,sid));as(student);assertEquals(rid,exams.start(eid).getRecordId());
    }
    @Test void loginRateBucketsEnforceSharedLimitsAndExpireWithoutLeakingAccountExistence() {
        String name="limit"+UUID.randomUUID(),ip="test-ip-"+UUID.randomUUID();
        for(int i=0;i<10;i++)loginLimiter.acquire(name,ip);
        assertThrows(com.exam.security.LoginRateLimiter.Limited.class,()->loginLimiter.acquire(name,ip));
        assertEquals(0,loginLimiter.remaining(name));loginLimiter.success(name);assertEquals(10,loginLimiter.remaining(name));
        loginLimiter.acquire(name,ip);
        jdbc.update("UPDATE auth_rate_bucket SET window_start=? WHERE bucket_key=?",LocalDateTime.now().minusHours(1),"account:"+com.exam.security.TokenRevocationService.hash(name.toLowerCase(Locale.ROOT)));
        loginLimiter.acquire(name,ip);assertEquals(9,loginLimiter.remaining(name));
    }
    @Test void httpSecurityUsesRealErrorStatusesTraceIdsAndRejectsUntrustedCors() throws Exception {
        SecurityContextHolder.clearContext();
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/auth/login").contentType("application/json").content("{}"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest())
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().exists("X-Request-ID"));
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options("/api/auth/login").header("Origin","http://evil.example").header("Access-Control-Request-Method","POST"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options("/api/auth/login").header("Origin","http://localhost:5173").header("Access-Control-Request-Method","POST"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().doesNotExist("Access-Control-Allow-Credentials"));
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/health/live"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
    }
    @Test void loginHttpLimitsFailedAttemptsWithRetryAfterHeader() throws Exception {
        SecurityContextHolder.clearContext();String username="bad"+UUID.randomUUID().toString().substring(0,8);
        for(int i=0;i<10;i++)http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/auth/login").contentType("application/json").content("{\"username\":\""+username+"\",\"password\":\"wrong\"}"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnauthorized());
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/auth/login").contentType("application/json").content("{\"username\":\""+username+"\",\"password\":\"wrong\"}"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isTooManyRequests())
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().exists("Retry-After"));
    }
    @Test void answerBatchValidationIsAtomicAndUnchangedAnswersDoNotWriteAgain() {
        long rid=exams.start(eid).getRecordId();exams.saveAnswers(rid,Collections.singletonList(answer("A")));
        jdbc.update("UPDATE exam_answer SET updated_at=? WHERE record_id=?",LocalDateTime.of(2020,1,1,0,0),rid);
        exams.saveAnswers(rid,Collections.singletonList(answer("A")));
        assertEquals(2020,jdbc.queryForObject("SELECT updated_at FROM exam_answer WHERE record_id=?",java.sql.Timestamp.class,rid).toLocalDateTime().getYear());
        AnswerSaveRequest invalid=answer("B");invalid.setQuestionId(999999999L);
        assertThrows(com.exam.common.BizException.class,()->exams.saveAnswers(rid,Arrays.asList(answer("B"),invalid)));
        assertEquals("A",jdbc.queryForObject("SELECT student_answer FROM exam_answer WHERE record_id=?",String.class,rid));
    }
    @Autowired UserBatchStatusService batchStatus;
    private com.exam.dto.UserBatchStatusRequest statusRequest(Integer status, Long... ids) {
        com.exam.dto.UserBatchStatusRequest r=new com.exam.dto.UserBatchStatusRequest(); r.setStatus(status); r.setIds(Arrays.asList(ids)); return r;
    }
    @Test void bulkStatusSynchronizesProfilesDeduplicatesAndAuditsWithoutChangingHistory() {
        as(student); long rid=exams.start(eid).getRecordId(); exams.submit(rid,Collections.singletonList(answer("A"))); admin();
        long teacher=unusedTeacher();
        String password=jdbc.queryForObject("SELECT password FROM sys_user WHERE id=?",String.class,uid);
        UserBatchStatusService.StatusResult r=batchStatus.update(statusRequest(0,teacher,uid,uid));
        assertEquals(2,r.getSelectedCount()); assertEquals(2,r.getChangedCount()); assertEquals(0,r.getUnchangedCount());
        assertEquals(0,jdbc.queryForObject("SELECT status FROM student WHERE id=?",Integer.class,sid));
        assertEquals(password,jdbc.queryForObject("SELECT password FROM sys_user WHERE id=?",String.class,uid));
        assertEquals("FINISHED",records.selectById(rid).getRecordStatus());
        assertEquals("A",jdbc.queryForObject("SELECT student_answer FROM exam_answer WHERE record_id=?",String.class,rid));
        assertEquals(2,batchStatus.update(statusRequest(0,uid,teacher)).getUnchangedCount());
        assertEquals(2,batchStatus.update(statusRequest(1,uid,teacher)).getChangedCount());
        assertEquals(1,jdbc.queryForObject("SELECT status FROM student WHERE id=?",Integer.class,sid));
        assertEquals(3L,jdbc.queryForObject("SELECT COUNT(*) FROM sys_oper_log WHERE operation IN ('批量启用账号','批量停用账号') AND detail LIKE ?",Long.class,"%"+teacher+"%"));
    }
    @Test void bulkStatusIsAtomicForMissingAccountsAndCurrentAdministrator() {
        admin(); long teacher=unusedTeacher();
        assertThrows(com.exam.common.BizException.class,()->batchStatus.update(statusRequest(0,teacher,999999999L)));
        assertThrows(com.exam.common.BizException.class,()->batchStatus.update(statusRequest(0,teacher,1L)));
        assertEquals(1,jdbc.queryForObject("SELECT status FROM sys_user WHERE id=?",Integer.class,teacher));
        assertEquals(1,jdbc.queryForObject("SELECT status FROM sys_user WHERE id=1",Integer.class));
    }
    @Test void bulkStatusValidatesIdsStatusAndLiveAdministratorState() {
        assertThrows(com.exam.common.BizException.class,()->batchStatus.update(statusRequest(0,uid)));
        admin(); long teacher=unusedTeacher();
        for(com.exam.dto.UserBatchStatusRequest r:Arrays.asList(statusRequest(null,teacher),statusRequest(2,teacher),statusRequest(0),statusRequest(0,-1L),statusRequest(0,(Long)null)))
            assertThrows(com.exam.common.BizException.class,()->batchStatus.update(r));
        com.exam.dto.UserBatchStatusRequest r=statusRequest(0);r.setIds(Collections.nCopies(201,teacher));
        assertThrows(com.exam.common.BizException.class,()->batchStatus.update(r));
        as(new LoginUser(teacher,null,"stale","unused","Stale","ADMIN",true));
        assertThrows(com.exam.common.BizException.class,()->batchStatus.update(statusRequest(0,uid)));
        assertEquals(1,jdbc.queryForObject("SELECT status FROM sys_user WHERE id=?",Integer.class,uid));
    }
    @Test void bulkStatusImmediatelyRejectsOldJwtAndDisabledLoginAndCanEnableAgain() throws Exception {
        com.exam.dto.LoginRequest req=new com.exam.dto.LoginRequest();req.setUsername(student.getUsername());req.setPassword("testing-password");
        String token=auth.login(req).getToken(); admin(); batchStatus.update(statusRequest(0,uid));
        SecurityContextHolder.clearContext();
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/auth/me").header("Authorization","Bearer "+token))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnauthorized());
        assertThrows(org.springframework.security.authentication.DisabledException.class,()->auth.login(req));
        admin();batchStatus.update(statusRequest(1,uid));assertNotNull(auth.login(req).getToken());
    }
    @Test void bulkStatusHttpEndpointRejectsTeacherAndStudent() throws Exception {
        admin(); long teacher=unusedTeacher();
        com.exam.dto.LoginRequest req=new com.exam.dto.LoginRequest();req.setUsername(jdbc.queryForObject("SELECT username FROM sys_user WHERE id=?",String.class,teacher));req.setPassword("testing-password");
        String teacherToken=auth.login(req).getToken();req.setUsername(student.getUsername());String studentToken=auth.login(req).getToken();
        for(String token:Arrays.asList(teacherToken,studentToken)) {
            SecurityContextHolder.clearContext();
            http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/users/batch-status").header("Authorization","Bearer "+token).contentType("application/json").content(json.writeValueAsBytes(statusRequest(0,uid))))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
        }
        req.setUsername("admin");req.setPassword("integration-admin-password");String token=auth.login(req).getToken();SecurityContextHolder.clearContext();
        String body=http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/users/batch-status").header("Authorization","Bearer "+token).contentType("application/json").content(json.writeValueAsBytes(statusRequest(0,teacher))))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk()).andReturn().getResponse().getContentAsString();
        assertEquals(1,json.readTree(body).path("data").path("changedCount").asInt());
    }
    @Test void concurrentAdministratorsCannotDisableEachOtherUsingStaleAuthorization() throws Exception {
        admin();List<LoginUser> actors=new ArrayList<>();
        for(int i=0;i<2;i++) {
            long id=unusedTeacher();jdbc.update("UPDATE sys_user SET role='ADMIN' WHERE id=?",id);
            actors.add(new LoginUser(id,null,"batch-admin"+id,"unused","Admin","ADMIN",true));
        }
        ExecutorService pool=Executors.newFixedThreadPool(2);CountDownLatch ready=new CountDownLatch(2),go=new CountDownLatch(1);
        List<Future<Boolean>> futures=new ArrayList<>();
        for(int i=0;i<2;i++) { final int index=i;futures.add(pool.submit(()->{
            as(actors.get(index));ready.countDown();try {go.await();batchStatus.update(statusRequest(0,actors.get(1-index).getUserId()));return true;}
            catch(com.exam.common.BizException expected){return false;}finally{SecurityContextHolder.clearContext();}
        }));}
        try {
            assertTrue(ready.await(5,TimeUnit.SECONDS));go.countDown();int successes=0;for(Future<Boolean> f:futures)if(f.get(15,TimeUnit.SECONDS))successes++;
            assertEquals(1,successes);assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM sys_user WHERE id IN (?,?) AND status=1",Long.class,actors.get(0).getUserId(),actors.get(1).getUserId()));
        } finally {pool.shutdownNow();}
    }

    @Autowired BatchDeleteService batchDelete;
    private com.exam.dto.BatchDeleteRequest selection(Long... ids) {
        com.exam.dto.BatchDeleteRequest req=new com.exam.dto.BatchDeleteRequest(); req.setIds(Arrays.asList(ids)); return req;
    }
    private long unusedClass() {
        com.exam.entity.SchoolClass c=new com.exam.entity.SchoolClass(); c.setClassName("Delete "+UUID.randomUUID()); return schoolClasses.save(c);
    }
    private long unusedTeacher() {
        com.exam.dto.UserSaveRequest req=new com.exam.dto.UserSaveRequest(); req.setUsername("del"+UUID.randomUUID().toString().substring(0,12));
        req.setRealName("Delete Teacher"); req.setRole("TEACHER"); req.setStatus(1); req.setPassword("testing-password"); accounts.saveUser(req);
        return jdbc.queryForObject("SELECT id FROM sys_user WHERE username=?",Long.class,req.getUsername());
    }
    @Test void bulkAccountDeletionDeduplicatesAndCannotDeleteCurrentAdminAtomically() {
        admin(); long a=unusedTeacher(),b=unusedTeacher();
        assertThrows(com.exam.common.BizException.class,()->batchDelete.delete("users",selection(a,1L)));
        assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM sys_user WHERE id=?",Long.class,a));
        assertEquals(2,batchDelete.delete("users",selection(b,a,a)).getDeletedCount());
        assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM sys_user WHERE id IN (?,?) AND status=0",Long.class,a,b));
    }
    @Test void bulkStudentDeletionPreservesProfilesAndInvalidatesExistingJwt() throws Exception {
        admin(); long c=unusedClass(); com.exam.dto.LoginVO a=registerIn(c,"Delete A"),b=registerIn(c,"Delete B"); admin();
        assertEquals(2,batchDelete.delete("students",selection(a.getStudentId(),b.getStudentId())).getDeletedCount());
        assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM sys_user WHERE id IN (?,?) AND status=0",Long.class,a.getUserId(),b.getUserId()));
        assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM student WHERE class_id=?",Long.class,c));
        SecurityContextHolder.clearContext();
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/auth/me").header("Authorization","Bearer "+a.getToken()))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnauthorized());
    }
    @Test void accountDeletionPreservesClassAssignmentEvenBeforeStarting() {
        admin();long c=unusedClass();com.exam.dto.LoginVO a=registerIn(c,"Unused");admin();
        assertEquals(2,batchDelete.delete("students",selection(a.getStudentId(),sid)).getDeletedCount());
        assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM student WHERE id=?",Long.class,a.getStudentId()));
        assertEquals(cid,jdbc.queryForObject("SELECT class_id FROM student WHERE id=?",Long.class,sid));
        assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM exam_class WHERE exam_id=? AND class_id=?",Long.class,eid,cid));
    }
    @Test void bulkClassesRejectOccupiedAndExamLinkedRowsAndDeleteOnlyEmptyClasses() {
        admin(); long a=unusedClass(), b=unusedClass();
        assertThrows(com.exam.common.BizException.class,()->batchDelete.delete("classes",selection(a,cid)));
        assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM school_class WHERE id=?",Long.class,a));
        jdbc.update("INSERT INTO exam_class(exam_id,class_id) VALUES (?,?)",eid,b);
        assertThrows(com.exam.common.BizException.class,()->batchDelete.delete("classes",selection(b)));
        assertEquals(1,batchDelete.delete("classes",selection(a)).getDeletedCount());
    }
    @Test void bulkAccountsProtectTeachersWithContentAndStudentHistory() {
        admin(); long t=unusedTeacher();
        jdbc.update("INSERT INTO knowledge_point(name,created_by) VALUES ('Owned',?)",t);
        assertEquals(1,batchDelete.delete("users",selection(t)).getDeletedCount());
        as(student); long rid=exams.start(eid).getRecordId(); exams.submit(rid,Collections.singletonList(answer("A"))); admin();
        assertEquals(1,batchDelete.delete("students",selection(sid)).getDeletedCount());
        assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM exam_record WHERE id=?",Long.class,rid));
    }
    @Test void bulkDeleteValidatesIdsAndRoleBoundaries() {
        assertThrows(com.exam.common.BizException.class,()->batchDelete.delete("classes",selection(cid)));
        admin();
        for(com.exam.dto.BatchDeleteRequest r:Arrays.asList(selection(),selection(-1L),selection((Long)null),selection(999999999L)))
            assertThrows(com.exam.common.BizException.class,()->batchDelete.delete("classes",r));
        com.exam.dto.BatchDeleteRequest huge=selection(); huge.setIds(Collections.nCopies(201,1L));
        assertThrows(com.exam.common.BizException.class,()->batchDelete.delete("classes",huge));
        long t=unusedTeacher(),c=unusedClass(); jdbc.update("UPDATE school_class SET managed_by=? WHERE id=?",t,c); as(new LoginUser(t,null,"teacher","unused","Teacher","TEACHER",true));
        assertThrows(com.exam.common.BizException.class,()->batchDelete.delete("users",selection(t)));
        assertEquals(1,batchDelete.delete("classes",selection(c)).getDeletedCount());
    }

    @Test void databaseReferencesPreventOrphanedExamHistoryAndDeletionIsAudited() {
        as(student); exams.start(eid); admin();
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->jdbc.update("DELETE FROM student WHERE id=?",sid));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->jdbc.update("DELETE FROM school_class WHERE id=?",cid));
        long t=unusedTeacher(); batchDelete.delete("users",selection(t));
        assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM sys_oper_log WHERE operation='删除账号（保留全部数据）' AND detail LIKE ?",Long.class,"userId="+t+";%"));
    }


    @Test void stopKeepsPlannedEndAndRecordsActualStopIdempotently() {
        admin();LocalDateTime planned=manage.requireExam(eid).getEndTime();manage.stop(eid);
        LocalDateTime stopped=manage.requireExam(eid).getStoppedAt();assertNotNull(stopped);assertEquals(planned,manage.requireExam(eid).getEndTime());
        manage.stop(eid);assertEquals(stopped,manage.requireExam(eid).getStoppedAt());
    }
    @Test void archiveReleasesRosterButSnapshotSurvivesStudentAndClassDeletion() {
        admin();manage.stop(eid);manage.archive(eid);String name=manage.detail(eid).getClassNames().get(0);
        assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM exam_class WHERE exam_id=?",Long.class,eid));
        assertEquals(1,batchDelete.delete("students",selection(sid)).getDeletedCount());
        assertThrows(com.exam.common.BizException.class,()->batchDelete.delete("classes",selection(cid)));
        assertEquals(name,manage.detail(eid).getClassNames().get(0));assertEquals(1,manage.monitor(eid).size());
        manage.restore(eid);assertEquals("FINISHED",manage.requireExam(eid).getStatus());
    }
    @Test void historicalQuestionsAndPapersCanRetireTrashRestoreAndDeepCopyWithoutChangingAnswerSnapshot() {
        as(student);long rid=exams.start(eid).getRecordId();exams.submit(rid,Collections.singletonList(answer("A")));admin();manage.stop(eid);manage.archive(eid);
        long pid=manage.requireExam(eid).getPaperId();String original=jdbc.queryForObject("SELECT question_content_snapshot FROM exam_answer WHERE record_id=?",String.class,rid);
        lifecycle.state("questions",qid,"retire");lifecycle.state("papers",pid,"retire");assertFalse(paperService.options().stream().anyMatch(p->p.getId()==pid));
        lifecycle.state("questions",qid,"trash");lifecycle.state("questions",qid,"restore");assertEquals(2,jdbc.queryForObject("SELECT status FROM question WHERE id=?",Integer.class,qid));
        long copy=lifecycle.copy("papers",pid);long copiedQuestion=paperService.detail(copy).getQuestions().get(0).getQuestionId();assertNotEquals(qid,copiedQuestion);
        com.exam.dto.QuestionSaveRequest edit=new com.exam.dto.QuestionSaveRequest();edit.setQuestionType("FILL");edit.setContent("New private version");edit.setCorrectAnswer("B");edit.setDefaultScore(BigDecimal.TEN);edit.setPrimaryKnowledgePointId(null);
        // The synthetic source fixture is a bank question without knowledge; use imported-copy flow.
        jdbc.update("UPDATE question SET source_type='PAPER' WHERE id=?",copiedQuestion);
        paperService.editCopiedQuestion(copy,copiedQuestion,edit);
        assertEquals(original,jdbc.queryForObject("SELECT question_content_snapshot FROM exam_answer WHERE record_id=?",String.class,rid));
        assertEquals(original,jdbc.queryForObject("SELECT content FROM question WHERE id=?",String.class,qid));
        assertEquals(409,assertThrows(com.exam.common.BizException.class,()->lifecycle.purge("questions",qid,original)).getCode());
    }
    @Test void emptyArchivedExamCanBeBackedUpAndPurgedInDependencyOrder() throws Exception {
        admin();manage.stop(eid);manage.archive(eid);long pid=manage.requireExam(eid).getPaperId();String title=manage.requireExam(eid).getExamName();
        lifecycle.state("exams",eid,"trash");assertEquals("DELETED",manage.detail(eid).getRuntimeStatus());
        String backup=String.valueOf(lifecycle.purge("exams",eid,title).get("backupId"));assertTrue(java.nio.file.Files.readString(lifecycleBackups.resolve(backup)).contains("audience"));
        assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM exam WHERE id=?",Long.class,eid));
        lifecycle.state("papers",pid,"trash");lifecycle.purge("papers",pid,title);lifecycle.state("questions",qid,"trash");lifecycle.purge("questions",qid,title);
        assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM question_option WHERE question_id=?",Long.class,qid));
    }
    @Test void backupFailureBlocksPhysicalCleanupAndPreservesRows() throws Exception {
        admin();manage.stop(eid);manage.archive(eid);String title=manage.requireExam(eid).getExamName();lifecycle.state("exams",eid,"trash");
        java.nio.file.Path file=lifecycleBackups.resolve("not-a-directory");java.nio.file.Files.writeString(file,"blocked");org.springframework.test.util.ReflectionTestUtils.setField(lifecycle,"backupDirectory",file.toString());
        assertEquals(503,assertThrows(com.exam.common.BizException.class,()->lifecycle.purge("exams",eid,title)).getCode());assertEquals("DELETED",manage.requireExam(eid).getStatus());
    }
    @Test void realAnswerRecordsCannotBePurgedAndRemainReviewableFromTrash() {
        as(student);long rid=exams.start(eid).getRecordId();exams.submit(rid,Collections.singletonList(answer("A")));admin();manage.stop(eid);manage.archive(eid);lifecycle.state("exams",eid,"trash");
        assertEquals(409,assertThrows(com.exam.common.BizException.class,()->lifecycle.purge("exams",eid,manage.requireExam(eid).getExamName())).getCode());
        assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM exam_answer WHERE record_id=?",Long.class,rid));as(student);assertNotNull(exams.review(rid));admin();lifecycle.state("exams",eid,"restore");assertEquals("ARCHIVED",manage.requireExam(eid).getStatus());
    }
    @Test void retirementReleasesNamesAndCannotBeBypassedThroughOrdinaryEnable() {
        admin();long teacher=unusedTeacher();String name=jdbc.queryForObject("SELECT username FROM sys_user WHERE id=?",String.class,teacher);
        jdbc.update("UPDATE question SET created_by=? WHERE id=?",teacher,qid);retirement.retire(teacher,false,name);
        assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM sys_user WHERE username=?",Long.class,name));assertEquals(teacher,jdbc.queryForObject("SELECT created_by FROM question WHERE id=?",Long.class,qid));
        assertEquals(409,assertThrows(com.exam.common.BizException.class,()->batchStatus.update(statusRequest(1,teacher))).getCode());
        com.exam.dto.UserSaveRequest req=new com.exam.dto.UserSaveRequest();req.setUsername(name);req.setRealName("New identity");req.setRole("TEACHER");req.setStatus(1);req.setPassword("testing-password");accounts.saveUser(req);
        assertEquals(409,assertThrows(com.exam.common.BizException.class,()->retirement.restore(teacher,null,null)).getCode());retirement.restore(teacher,name+"restored",null);assertEquals(0,jdbc.queryForObject("SELECT status FROM sys_user WHERE id=?",Integer.class,teacher));
    }
    @Test void transferIncludesTrashAndClassOwnershipButPreservesHistoricalMarker() {
        admin();long source=unusedTeacher(),target=unusedTeacher();jdbc.update("UPDATE question SET created_by=?,status=0 WHERE id=?",source,qid);jdbc.update("UPDATE school_class SET managed_by=? WHERE id=?",source,cid);
        retirement.transfer(source,target);assertEquals(target,jdbc.queryForObject("SELECT created_by FROM question WHERE id=?",Long.class,qid));assertEquals(target,jdbc.queryForObject("SELECT managed_by FROM school_class WHERE id=?",Long.class,cid));
        assertEquals(1,batchDelete.delete("users",selection(source)).getDeletedCount());
    }
    @Test void teachersOnlyDeleteTheirManagedClassesAndStudentsAndCannotAssignThemselvesOtherClasses() {
        admin();manage.stop(eid);manage.archive(eid);long teacher=unusedTeacher(),other=unusedClass();jdbc.update("UPDATE school_class SET managed_by=? WHERE id=?",teacher,cid);
        as(new LoginUser(teacher,null,"teacher","unused","Teacher","TEACHER",true));
        assertEquals(403,assertThrows(com.exam.common.BizException.class,()->deletionWorkflow.preview("classes",selection(other))).getCode());assertEquals(403,assertThrows(com.exam.common.BizException.class,()->batchDelete.delete("classes",selection(other))).getCode());
        com.exam.entity.SchoolClass forged=new com.exam.entity.SchoolClass();forged.setId(other);forged.setClassName("Hijacked");forged.setManagedBy(teacher);assertThrows(com.exam.common.BizException.class,()->schoolClasses.save(forged));
        assertEquals(1,batchDelete.delete("students",selection(sid)).getDeletedCount());assertThrows(com.exam.common.BizException.class,()->batchDelete.delete("classes",selection(cid)));
    }
    @Test void wrongHttpMethodsAndUnknownRoutesUse405And404InsteadOf500() throws Exception {
        String token=tokenFactory.createToken(1L,"admin","ADMIN",jdbc.queryForObject("SELECT password FROM sys_user WHERE id=1",String.class));
        SecurityContextHolder.clearContext();
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/auth/login")).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isMethodNotAllowed()).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Allow","POST"));
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/classes/999999").header("Authorization","Bearer "+token)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isMethodNotAllowed());
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/no-such-endpoint-acceptance").header("Authorization","Bearer "+token)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNotFound());
    }
}
