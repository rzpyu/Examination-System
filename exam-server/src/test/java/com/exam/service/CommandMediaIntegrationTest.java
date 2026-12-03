package com.exam.service;

import com.exam.common.BizException;
import com.exam.dto.*;
import com.exam.security.*;
import com.exam.util.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.io.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:command_media;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","exam.jwt-secret=integration-test-secret-at-least-32-bytes-long","exam.bootstrap-admin-password=integration-admin-password","exam.demo-data=false","exam.timeout-scan-ms=600000","exam.away-scan-ms=600000","spring.profiles.active=h2"})
@AutoConfigureMockMvc
class CommandMediaIntegrationTest {
    @Autowired JdbcTemplate jdbc; @Autowired QuestionService questions; @Autowired QuestionMediaService media;
    @Autowired StudentExamService exams; @Autowired MockMvc http; @Autowired JwtUtil jwt; @Autowired ObjectMapper json;
    @Autowired ResourceLifecycleService lifecycle;
    String tag;long teacher,studentUser,student,chapter,leaf,cid;String image,analysisImage;
    @BeforeEach void seed() throws Exception {
        tag="media_"+UUID.randomUUID().toString().substring(0,8);
        jdbc.update("INSERT INTO sys_user(username,password,role,real_name) VALUES (?,'unused','TEACHER',?)",tag,tag);teacher=id("sys_user","username",tag);
        jdbc.update("INSERT INTO sys_user(username,password,role,real_name) VALUES (?,'unused','STUDENT',?)",tag+"s",tag);studentUser=id("sys_user","username",tag+"s");
        jdbc.update("INSERT INTO school_class(class_name,managed_by) VALUES (?,?)",tag,teacher);cid=id("school_class","class_name",tag);
        jdbc.update("INSERT INTO student(user_id,student_no,name,phone,class_id) VALUES (?,?,?,'13800000001',?)",studentUser,tag,tag,cid);student=id("student","student_no",tag);
        jdbc.update("INSERT INTO knowledge_point(name,parent_id,created_by) VALUES (?,0,?)",tag,teacher);chapter=id("knowledge_point","name",tag);
        jdbc.update("INSERT INTO knowledge_point(name,parent_id,created_by) VALUES (?,?,?)",tag+"leaf",chapter,teacher);leaf=id("knowledge_point","name",tag+"leaf");
        as(teacher,"TEACHER");image=(String)media.upload(png(16,12)).get("id");analysisImage=(String)media.upload(png(15,11)).get("id");
    }
    @AfterEach void clear(){SecurityContextHolder.clearContext();}
    long id(String table,String field,String value){return jdbc.queryForObject("SELECT id FROM "+table+" WHERE "+field+"=?",Long.class,value);}
    void as(long uid,String role){LoginUser u=new LoginUser(uid,"STUDENT".equals(role)?student:null,tag,"unused",tag,role,true);SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(u,null,u.getAuthorities()));}
    String token(long uid,String role){return jwt.createToken(uid,uid==1?"admin":uid==teacher?tag:tag+"s",role,uid==1?jdbc.queryForObject("SELECT password FROM sys_user WHERE id=1",String.class):"unused");}
    MockMultipartFile png(int w,int h) throws Exception {ByteArrayOutputStream out=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB),"PNG",out);return new MockMultipartFile("file","test.png","image/png",out.toByteArray());}
    QuestionSaveRequest command(){QuestionSaveRequest r=new QuestionSaveRequest();r.setQuestionType("COMMAND");r.setContent(tag+" 写出列出所有文件的命令");r.setCorrectAnswer("ls -la");r.setAnalysis("区分大小写");r.setPrimaryKnowledgePointId(leaf);r.setDefaultScore(new BigDecimal("5"));r.setContentImageIds(Arrays.asList(image));r.setAnalysisImageIds(Arrays.asList(analysisImage));QuestionExtras.CommandRule rule=new QuestionExtras.CommandRule();rule.setAlternatives(Arrays.asList("ls -al"));r.setCommandRule(rule);return r;}
    long start(long q){
        jdbc.update("INSERT INTO exam_paper(paper_name,total_score,pass_score,question_count,created_by) VALUES (?,5,3,1,?)",tag,teacher);long p=id("exam_paper","paper_name",tag);
        jdbc.update("INSERT INTO exam_paper_question(paper_id,question_id,question_score,sort_no) VALUES (?,?,5,1)",p,q);
        jdbc.update("INSERT INTO exam(exam_name,paper_id,start_time,end_time,duration_minutes,allow_submit_minutes,result_visible,answer_visible,anti_cheat_enabled,status,created_by) VALUES (?,?,?,?,30,0,1,1,0,'PUBLISHED',?)",tag,p,LocalDateTime.now().minusMinutes(1),LocalDateTime.now().plusHours(1),teacher);long e=id("exam","exam_name",tag);
        jdbc.update("INSERT INTO exam_class(exam_id,class_id) VALUES (?,?)",e,cid);as(studentUser,"STUDENT");return exams.start(e).getRecordId();
    }
    @Test void commandRulesAreCaseSensitiveAndNeverIgnoreInternalShellSyntax(){
        String rule=QuestionExtras.encode(command().getCommandRule());assertTrue(QuestionExtras.matchCommand(" ls -al ","ls -la",rule));assertFalse(QuestionExtras.matchCommand("LS -la","ls -la",rule));assertFalse(QuestionExtras.matchCommand("ls  -la","ls -la",rule));assertFalse(QuestionExtras.matchCommand("ls -la; rm -rf /","ls -la",rule));
        QuestionExtras.CommandRule exact=new QuestionExtras.CommandRule();exact.setMode("EXACT");assertFalse(QuestionExtras.matchCommand(" ls -la ","ls -la",QuestionExtras.encode(exact)));assertTrue(ScoreCalculator.match("COMMAND","ls -la","ls -la"));assertFalse(ScoreCalculator.match("COMMAND","LS -la","ls -la"));
    }
    @Test void invalidRulesAndMissingImagesCannotCreateQuestions(){
        QuestionSaveRequest r=command();r.getCommandRule().setMode("SHELL");assertThrows(BizException.class,()->questions.save(r));r.getCommandRule().setMode("TRIM");r.setContentImageIds(Arrays.asList(UUID.randomUUID().toString()));assertThrows(BizException.class,()->questions.save(r));assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM question WHERE content=?",Integer.class,r.getContent()));
    }
    @Test void mediaValidationRejectsCorruptMimeSpoofedOversizeAndTooManyPixels() throws Exception {
        assertThrows(BizException.class,()->media.upload(new MockMultipartFile("file","bad.png","image/png","not png".getBytes())));
        assertThrows(BizException.class,()->media.upload(new MockMultipartFile("file","bad.jpg","image/jpeg",png(2,2).getBytes())));
        assertThrows(BizException.class,()->media.upload(new MockMultipartFile("file","bad.svg","image/svg+xml","<svg/>".getBytes())));
        assertThrows(BizException.class,()->media.upload(new MockMultipartFile("file","large.png","image/png",new byte[5*1024*1024+1])));
        assertThrows(BizException.class,()->media.upload(png(4097,1)));
    }
    @Test void immutableUploadRoundTripAndEmptyLegacyMetadataWork() {
        assertEquals("image/png",media.read(image).getHeaders().getContentType().toString());assertTrue(media.read(image).getBody().length>0);assertEquals(Collections.emptyList(),QuestionExtras.ids(null));assertEquals("COMMAND",QuestionTypes.fromLabel("命令考察"));assertFalse(QuestionTypes.isSubjective("COMMAND"));
    }
    @Test void saveEditReplaceRemoveAndCopyRetainIndependentImageAssociations(){
        QuestionSaveRequest r=command();long q=questions.save(r);assertEquals(Arrays.asList(image),questions.detail(q).getContentImageIds());long copy=lifecycle.copy("questions",q);r.setId(q);r.setContentImageIds(Arrays.asList(analysisImage));r.setAnalysisImageIds(Collections.emptyList());questions.save(r);assertEquals(Arrays.asList(image),questions.detail(copy).getContentImageIds());assertEquals(Collections.emptyList(),questions.detail(q).getAnalysisImageIds());assertNotNull(media.bytes(image));
    }
    @Test void foreignTeacherCannotAttachOrReadPrivateUnreferencedImages() throws Exception {
        jdbc.update("INSERT INTO sys_user(username,password,role,real_name) VALUES (?,'unused','TEACHER',?)",tag+"other",tag);long foreign=id("sys_user","username",tag+"other");as(foreign,"TEACHER");assertThrows(BizException.class,()->questions.saveImported(command()));SecurityContextHolder.clearContext();String tok=jwt.createToken(foreign,tag+"other","TEACHER","unused");http.perform(get("/api/question-media/"+image).header("Authorization","Bearer "+tok)).andExpect(status().isNotFound());http.perform(get("/api/question-media/"+image)).andExpect(status().isUnauthorized());
    }
    @Test void studentSeesOnlyOwnSnapshotImagesAndGetsFullScoreForEquivalentCommand() throws Exception {
        long q=questions.save(command());long rid=start(q);String tok=token(studentUser,"STUDENT");
        String take=json.writeValueAsString(exams.start(jdbc.queryForObject("SELECT exam_id FROM exam_record WHERE id=?",Long.class,rid)));
        assertTrue(take.contains(image));assertFalse(take.contains(analysisImage));assertFalse(take.contains("ls -al"));assertFalse(take.contains("ls -la"));
        SecurityContextHolder.clearContext();http.perform(get("/api/student/records/"+rid+"/media/"+image).header("Authorization","Bearer "+tok)).andExpect(status().isOk());http.perform(get("/api/student/records/"+rid+"/media/"+analysisImage).header("Authorization","Bearer "+tok)).andExpect(status().isNotFound());http.perform(get("/api/question-media/"+image).header("Authorization","Bearer "+tok)).andExpect(status().isForbidden());
        as(studentUser,"STUDENT");AnswerSaveRequest answer=new AnswerSaveRequest();answer.setQuestionId(q);answer.setStudentAnswer(" ls -al ");exams.submit(rid,Arrays.asList(answer));assertEquals(0,jdbc.queryForObject("SELECT objective_score FROM exam_record WHERE id=?",BigDecimal.class,rid).compareTo(new BigDecimal("5")));assertTrue(exams.review(rid).getQuestions().get(0).getAnalysisImageIds().contains(analysisImage));
        jdbc.update("UPDATE exam SET answer_visible=0 WHERE id=(SELECT exam_id FROM exam_record WHERE id=?)",rid);assertNull(exams.review(rid).getQuestions().get(0).getAnalysisImageIds());assertThrows(BizException.class,()->exams.requireMedia(rid,analysisImage));
    }
    @Test void historicalRuleAndImagesRemainStableWhenLiveQuestionRowsChange(){
        long q=questions.save(command());long rid=start(q);jdbc.update("UPDATE question SET command_rule=?,content_image_ids='[]',analysis_image_ids='[]',correct_answer='wrong' WHERE id=?","{\"mode\":\"EXACT\",\"alternatives\":[]}",q);AnswerSaveRequest a=new AnswerSaveRequest();a.setQuestionId(q);a.setStudentAnswer(" ls -al ");exams.submit(rid,Arrays.asList(a));assertTrue(exams.review(rid).getQuestions().get(0).getContentImageIds().contains(image));assertEquals(0,jdbc.queryForObject("SELECT objective_score FROM exam_record WHERE id=?",BigDecimal.class,rid).compareTo(new BigDecimal("5")));
    }
}
