package com.exam.service;
import com.exam.dto.*;
import com.exam.entity.*;
import com.exam.security.LoginUser;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.context.SecurityContextHolder;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import java.io.*;
import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:online_exam_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000","exam.jwt-secret=integration-test-secret-at-least-32-bytes-long","exam.bootstrap-admin-password=integration-admin-password","exam.demo-data=false","exam.timeout-scan-ms=600000","exam.away-scan-ms=600000","spring.profiles.active=h2"})
@org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
class PaperWorkflowIntegrationTest {
    @Autowired FixedPaperImportService fixed;
    @Autowired RandomPaperService random;
    @Autowired CatalogService catalog;
    @Autowired QuestionService questions;
    @Autowired PaperService papers;
    @Autowired JdbcTemplate jdbc;
    @Autowired AccountService accounts;
    @Autowired ExamManageService manage;
    @Autowired SchoolClassService schoolClasses;
    @Autowired AuthService auth;
    @Autowired StudentExamService exams;
    @BeforeEach void identity(){OnlineExamIntegrationTest.as(new LoginUser(1L,null,"admin","unused","Admin","ADMIN",true));}
    @AfterEach void clear(){SecurityContextHolder.clearContext();}
    long point(long parent,String name){KnowledgePoint k=new KnowledgePoint();k.setParentId(parent);k.setName(name+UUID.randomUUID());return catalog.saveKnowledge(k).getId();}
    QuestionSaveRequest question(long kp,String type,int difficulty){QuestionSaveRequest q=new QuestionSaveRequest();q.setPrimaryKnowledgePointId(kp);q.setQuestionType(type);q.setContent("Workflow "+UUID.randomUUID());q.setCorrectAnswer("answer");q.setDefaultScore(BigDecimal.valueOf(2));q.setDifficulty(difficulty);q.setVisibility("PUBLIC");if(type.equals("SINGLE")){List<QuestionSaveRequest.OptionItem> list=new ArrayList<>();for(int i=0;i<2;i++){QuestionSaveRequest.OptionItem o=new QuestionSaveRequest.OptionItem();o.setOptionKey(i==0?"A":"B");o.setOptionContent("Option "+i);o.setIsCorrect(i==0?1:0);list.add(o);}q.setOptions(list);}return q;}
    FixedPaperImportService.Preview template(String format)throws Exception{ByteArrayOutputStream b=new ByteArrayOutputStream();fixed.template(format,b);return fixed.preview(new MockMultipartFile("file","test."+(format.equals("WORD")?"docx":"xlsx"),"application/octet-stream",b.toByteArray()));}
    FixedPaperImportService.CreateRequest imported(FixedPaperImportService.Preview p){FixedPaperImportService.CreateRequest r=new FixedPaperImportService.CreateRequest();r.setPaperName("Import "+UUID.randomUUID());r.setFormat(p.getFormat());r.setQuestions(p.getRows().stream().map(FixedPaperImportService.PreviewRow::getQuestion).collect(Collectors.toList()));return r;}
    @Test void excelAndWordTemplatesPreviewWithoutWritesAndCreatePrivateStandalonePapers()throws Exception{
        for(String format:Arrays.asList("EXCEL","WORD")){
            long before=jdbc.queryForObject("SELECT COUNT(*) FROM question",Long.class);FixedPaperImportService.Preview p=template(format);assertEquals(1,p.getValidCount());assertEquals(0,p.getErrorCount());assertEquals(before,jdbc.queryForObject("SELECT COUNT(*) FROM question",Long.class));
            long id=fixed.create(imported(p));PaperService.PaperVO paper=papers.detail(id);assertEquals("FIXED",paper.getPaper().getPaperType());assertEquals("IMPORT_"+format,paper.getPaper().getOrigin());
            long qid=paper.getQuestions().get(0).getQuestionId();assertEquals("PAPER",jdbc.queryForObject("SELECT source_type FROM question WHERE id=?",String.class,qid));assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM question_knowledge WHERE question_id=?",Long.class,qid));
            assertFalse(questions.page(1,200,null,null,null,"查看当前目录").getRecords().stream().anyMatch(q->q.getId()==qid));
        }
    }
    @Test void wordParagraphsRecognizeTypesOptionsAnswersAndScores()throws Exception{
        ByteArrayOutputStream out=new ByteArrayOutputStream();try(XWPFDocument doc=new XWPFDocument()){for(String line:Arrays.asList("【单选题】","1. 查看目录？","A. pwd","B. cd","答案：A","分值：5","【填空题】","2. Linux 内核名称是____","答案：Linux","分值：3"))doc.createParagraph().createRun().setText(line);doc.write(out);}
        FixedPaperImportService.Preview p=fixed.preview(new MockMultipartFile("file","old-paper.docx","",out.toByteArray()));assertEquals(2,p.getValidCount());assertEquals("FILL",p.getRows().get(1).getQuestion().getQuestionType());assertEquals(0,new BigDecimal("3").compareTo(p.getRows().get(1).getQuestion().getDefaultScore()));
    }
    @Test void invalidImportIsAtomicAndCannotOverwriteSuppliedQuestionId()throws Exception{
        long root=point(0,"Chapter"),kp=point(root,"Leaf"),bank=questions.save(question(kp,"FILL",1));
        FixedPaperImportService.CreateRequest req=imported(template("EXCEL"));req.getQuestions().get(0).setId(bank);long id=fixed.create(req);assertNotEquals(bank,papers.detail(id).getQuestions().get(0).getQuestionId());assertEquals("BANK",jdbc.queryForObject("SELECT source_type FROM question WHERE id=?",String.class,bank));
        req=imported(template("EXCEL"));req.getQuestions().add(question(kp,"FILL",1));req.getQuestions().get(1).setCorrectAnswer("");long n=jdbc.queryForObject("SELECT COUNT(*) FROM exam_paper",Long.class);FixedPaperImportService.CreateRequest invalid=req;assertThrows(com.exam.common.BizException.class,()->fixed.create(invalid));assertEquals(n,jdbc.queryForObject("SELECT COUNT(*) FROM exam_paper",Long.class));
    }
    @Test void standaloneImportedPaperPublishesAndAutoScoresWithoutAnyKnowledgePoint()throws Exception{
        long pid=fixed.create(imported(template("EXCEL")));SchoolClass c=new SchoolClass();c.setClassName("Import Class "+UUID.randomUUID());long cid=schoolClasses.save(c);
        RegisterRequest register=new RegisterRequest();String name="w"+UUID.randomUUID().toString().substring(0,12);register.setUsername(name);register.setStudentNo(name);register.setRealName("Import Student");register.setPhone("13800000001");register.setClassId(cid);register.setPassword("testing-password");LoginVO u=auth.register(register);identity();
        ExamSaveRequest req=new ExamSaveRequest();req.setExamName("Imported Exam");req.setPaperId(pid);req.setClassIds(Collections.singletonList(cid));req.setStartTime(java.time.LocalDateTime.now().minusMinutes(1));req.setEndTime(java.time.LocalDateTime.now().plusHours(1));req.setDurationMinutes(30);long eid=manage.save(req);manage.publish(eid);
        OnlineExamIntegrationTest.as(new LoginUser(u.getUserId(),u.getStudentId(),name,"unused","Import Student","STUDENT",true));long rid=exams.start(eid).getRecordId();AnswerSaveRequest a=new AnswerSaveRequest();a.setQuestionId(papersId(pid));a.setStudentAnswer("A");exams.submit(rid,Collections.singletonList(a));assertEquals(0,new BigDecimal("5").compareTo(jdbc.queryForObject("SELECT total_score FROM exam_record WHERE id=?",BigDecimal.class,rid)));
    }
    long papersId(long pid){return jdbc.queryForObject("SELECT question_id FROM exam_paper_question WHERE paper_id=?",Long.class,pid);}
    RandomPaperRequest request(List<Long> chapters,List<List<Long>> leaves){RandomPaperRequest req=new RandomPaperRequest();req.setPaperName("Weighted "+UUID.randomUUID());req.setPassScore(BigDecimal.ZERO);List<RandomPaperRequest.TypeRule> types=new ArrayList<>();for(String type:Arrays.asList("SINGLE","FILL")){RandomPaperRequest.TypeRule t=new RandomPaperRequest.TypeRule();t.setQuestionType(type);t.setCount(type.equals("SINGLE")?6:4);t.setScore(BigDecimal.valueOf(2));types.add(t);}req.setTypes(types);List<RandomPaperRequest.ChapterRule> cs=new ArrayList<>();for(int i=0;i<chapters.size();i++){RandomPaperRequest.ChapterRule c=new RandomPaperRequest.ChapterRule();c.setChapterId(chapters.get(i));c.setWeight(1);List<RandomPaperRequest.KnowledgeRule> ks=new ArrayList<>();for(Long id:leaves.get(i)){RandomPaperRequest.KnowledgeRule k=new RandomPaperRequest.KnowledgeRule();k.setKnowledgePointId(id);k.setWeight(1);ks.add(k);}c.setKnowledgePoints(ks);cs.add(c);}req.setChapters(cs);List<RandomPaperRequest.DifficultyRule> ds=new ArrayList<>();for(int d:Arrays.asList(1,2)){RandomPaperRequest.DifficultyRule r=new RandomPaperRequest.DifficultyRule();r.setDifficulty(d);r.setWeight(1);ds.add(r);}req.setDifficulties(ds);return req;}
    @Test void hierarchicalRandomQuotasBalanceChaptersKnowledgeAndTypesWithoutDuplicates(){
        long a=point(0,"Permissions"),b=point(0,"Network");List<List<Long>> leaves=Arrays.asList(Arrays.asList(point(a,"rwx"),point(a,"ACL")),Arrays.asList(point(b,"IP"),point(b,"DNS")));
        for(List<Long> group:leaves)for(Long kp:group)for(String type:Arrays.asList("SINGLE","FILL"))for(int difficulty:Arrays.asList(1,2))for(int i=0;i<4;i++)questions.save(question(kp,type,difficulty));
        RandomPaperRequest req=request(Arrays.asList(a,b),leaves);RandomPaperService.Plan plan=random.preview(req);assertTrue(plan.isFeasible());assertEquals(10,plan.getTotal());
        Map<Long,Integer> perLeaf=plan.getCells().stream().collect(Collectors.groupingBy(RandomPaperService.Cell::getKnowledgePointId,Collectors.summingInt(RandomPaperService.Cell::getRequired)));assertEquals(Arrays.asList(2,2,3,3),perLeaf.values().stream().sorted().collect(Collectors.toList()));
        assertEquals(6,plan.getCells().stream().filter(c->c.getQuestionType().equals("SINGLE")).mapToInt(RandomPaperService.Cell::getRequired).sum());assertTrue(plan.getCells().stream().allMatch(c->c.getAvailable()==8));
        long pid=random.generate(req);PaperService.PaperVO p=papers.detail(pid);assertEquals("RANDOM",p.getPaper().getPaperType());assertNotNull(p.getPaper().getGenerationRule());assertEquals(10,p.getQuestions().stream().map(PaperService.PaperQuestionVO::getQuestionId).distinct().count());
    }
    @Test void shortageOrInvalidHierarchyCannotCreatePaperOrSilentlyBorrowOtherKnowledge(){
        long c=point(0,"Chapter"),kp=point(c,"Leaf"),other=point(0,"Other");RandomPaperRequest req=request(Collections.singletonList(c),Collections.singletonList(Collections.singletonList(kp)));long n=jdbc.queryForObject("SELECT COUNT(*) FROM exam_paper",Long.class);
        assertFalse(random.preview(req).isFeasible());assertFalse(random.preview(req).getShortages().isEmpty());assertThrows(com.exam.common.BizException.class,()->random.generate(req));assertEquals(n,jdbc.queryForObject("SELECT COUNT(*) FROM exam_paper",Long.class));
        req.getChapters().get(0).getKnowledgePoints().get(0).setKnowledgePointId(point(other,"Outside"));assertThrows(com.exam.common.BizException.class,()->random.preview(req));
    }
    @Test void questionBelongsToOneLeafAndDerivesChapterInsteadOfTrustingClientCategory(){
        long a=point(0,"Chapter"),kp=point(a,"ACL"),wrong=point(0,"Wrong");QuestionSaveRequest q=question(kp,"FILL",2);q.setCategoryId(wrong);long id=questions.save(q);assertEquals(a,questions.detail(id).getCategoryId());assertEquals(kp,questions.detail(id).getPrimaryKnowledgePointId());
        KnowledgePoint move=new KnowledgePoint();move.setId(kp);move.setParentId(wrong);move.setName("Moved");assertThrows(com.exam.common.BizException.class,()->catalog.saveKnowledge(move));assertThrows(com.exam.common.BizException.class,()->catalog.deleteKnowledge(kp));
    }
    @Test void randomPoolExcludesPrivateQuestionsOfAnotherTeacherAndSupportsExplicitWeights(){
        long c=point(0,"PrivateChapter"),kp=point(c,"PrivateLeaf");QuestionSaveRequest q=question(kp,"SINGLE",1);q.setVisibility("PRIVATE");questions.save(q);
        RandomPaperRequest req=request(Collections.singletonList(c),Collections.singletonList(Collections.singletonList(kp)));
        com.exam.dto.UserSaveRequest u=new com.exam.dto.UserSaveRequest();String username="private"+UUID.randomUUID().toString().substring(0,10);u.setUsername(username);u.setRealName("Teacher");u.setRole("TEACHER");u.setPassword("testing-password");u.setStatus(1);accounts.saveUser(u);
        long teacher=jdbc.queryForObject("SELECT id FROM sys_user WHERE username=?",Long.class,username);OnlineExamIntegrationTest.as(new LoginUser(teacher,null,username,"unused","Teacher","TEACHER",true));
        assertTrue(random.preview(req).getCells().stream().allMatch(cell->cell.getAvailable()==0));
        Map<String,Integer> weights=new LinkedHashMap<>();weights.put("A",3);weights.put("B",1);assertEquals(Integer.valueOf(8),RandomPaperService.allocate(10,weights).get("A"));assertEquals(Integer.valueOf(2),RandomPaperService.allocate(10,weights).get("B"));
    }

    RandomPaperRequest scoreRules(int[] counts,String[] scores,BigDecimal target,BigDecimal pass){
        long c=point(0,"ScoreChapter"),kp=point(c,"ScoreLeaf");
        RandomPaperRequest r=request(Collections.singletonList(c),Collections.singletonList(Collections.singletonList(kp)));
        List<RandomPaperRequest.TypeRule> rules=new ArrayList<>();
        for(int i=0;i<com.exam.util.QuestionTypes.ORDER.size();i++){
            String type=com.exam.util.QuestionTypes.ORDER.get(i);RandomPaperRequest.TypeRule t=new RandomPaperRequest.TypeRule();t.setQuestionType(type);t.setCount(counts[i]);t.setScore(scores[i]==null?null:new BigDecimal(scores[i]));rules.add(t);
            for(int j=0;j<counts[i];j++){
                QuestionSaveRequest q=question(kp,type,1);
                if(com.exam.util.QuestionTypes.isChoice(type)){
                    List<QuestionSaveRequest.OptionItem> opts=new ArrayList<>();for(int k=0;k<2;k++){QuestionSaveRequest.OptionItem o=new QuestionSaveRequest.OptionItem();o.setOptionKey(k==0?"A":"B");o.setOptionContent(k==0?"正确":"错误");o.setIsCorrect("MULTIPLE".equals(type)||k==0?1:0);opts.add(o);}q.setOptions(opts);
                }
                questions.save(q);
            }
        }
        r.setTypes(rules);r.setTotalScore(target);r.setPassScore(pass);
        r.getDifficulties().get(1).setWeight(0);return r;
    }
    @Test void allSevenTypesCanPreviewAndGenerateHundredPointsWithSeventyPass(){
        RandomPaperRequest r=scoreRules(new int[]{1,1,1,1,1,1,1},new String[]{"1","2","3","4","5","6","79"},new BigDecimal("100"),new BigDecimal("70"));
        RandomPaperService.Plan p=random.preview(r);assertTrue(p.isFeasible());assertEquals(7,p.getTotal());assertEquals(0,new BigDecimal("100").compareTo(p.getTotalScore()));
        PaperService.PaperVO paper=papers.detail(random.generate(r));assertEquals(7,paper.getQuestions().size());assertEquals(0,new BigDecimal("100").compareTo(paper.getPaper().getTotalScore()));assertEquals(0,new BigDecimal("70").compareTo(paper.getPaper().getPassScore()));
    }
    @Test void screenshotSevenRulePayloadWithZeroTypesIsAcceptedAndPreservesLegacyThirtyFiveTotal(){
        RandomPaperRequest r=scoreRules(new int[]{10,0,0,10,1,0,0},new String[]{"1",null,null,"2","5",null,null},null,new BigDecimal("35"));
        assertTrue(random.preview(r).isFeasible());PaperService.PaperVO p=papers.detail(random.generate(r));assertEquals(21,p.getQuestions().size());assertEquals(0,new BigDecimal("35").compareTo(p.getPaper().getTotalScore()));
    }
    @Test void hundredPointExamplePersistsExactlyAndDoesNotChangeBankDefaults(){
        RandomPaperRequest r=scoreRules(new int[]{10,0,0,10,1,0,0},new String[]{"2",null,null,"5","30",null,null},new BigDecimal("100"),new BigDecimal("70"));
        PaperService.PaperVO p=papers.detail(random.generate(r));assertEquals(21,p.getQuestions().size());assertEquals(0,new BigDecimal("100").compareTo(p.getPaper().getTotalScore()));assertEquals(0,new BigDecimal("70").compareTo(p.getPaper().getPassScore()));
        assertTrue(p.getQuestions().stream().allMatch(q->jdbc.queryForObject("SELECT default_score FROM question WHERE id=?",BigDecimal.class,q.getQuestionId()).compareTo(new BigDecimal("2"))==0));
    }
    @Test void targetMismatchReportsActualAndTargetAndWritesNothing(){
        RandomPaperRequest r=scoreRules(new int[]{1,0,0,0,0,0,0},new String[]{"35",null,null,null,null,null,null},new BigDecimal("100"),new BigDecimal("70"));
        long before=jdbc.queryForObject("SELECT COUNT(*) FROM exam_paper",Long.class);String message=assertThrows(com.exam.common.BizException.class,()->random.preview(r)).getMessage();assertTrue(message.contains("35分")&&message.contains("100分"));assertThrows(com.exam.common.BizException.class,()->random.generate(r));assertEquals(before,jdbc.queryForObject("SELECT COUNT(*) FROM exam_paper",Long.class));
    }
    @Test void normalizedDuplicateTypesAndUnknownTypesAreRejected(){
        RandomPaperRequest r=scoreRules(new int[]{1,0,0,0,0,0,0},new String[]{"100",null,null,null,null,null,null},new BigDecimal("100"),new BigDecimal("70"));
        r.getTypes().get(1).setQuestionType("single");assertTrue(assertThrows(com.exam.common.BizException.class,()->random.preview(r)).getMessage().contains("重复"));r.getTypes().get(1).setQuestionType("UNKNOWN");assertThrows(com.exam.common.BizException.class,()->random.preview(r));
    }
    @Test void invalidSelectedScoresAndPassThresholdAreNotClampedOrSaved(){
        RandomPaperRequest r=scoreRules(new int[]{1,0,0,0,0,0,0},new String[]{"100",null,null,null,null,null,null},new BigDecimal("100"),new BigDecimal("100.01"));
        assertTrue(assertThrows(com.exam.common.BizException.class,()->random.preview(r)).getMessage().contains("及格分"));assertEquals(new BigDecimal("100.01"),r.getPassScore());r.setPassScore(new BigDecimal("70.001"));assertThrows(com.exam.common.BizException.class,()->random.preview(r));r.setPassScore(new BigDecimal("70"));r.getTypes().get(0).setScore(new BigDecimal("0"));assertThrows(com.exam.common.BizException.class,()->random.preview(r));
    }
    @Test void decimalTotalsUseExactArithmeticAndOmittedTargetRemainsCompatible(){
        RandomPaperRequest r=scoreRules(new int[]{3,0,0,0,0,0,0},new String[]{"0.10",null,null,null,null,null,null},new BigDecimal("0.30"),new BigDecimal("0.20"));
        assertEquals(0,new BigDecimal("0.30").compareTo(random.preview(r).getTotalScore()));r.setTotalScore(null);assertEquals(0,new BigDecimal("0.30").compareTo(papers.detail(random.generate(r)).getPaper().getTotalScore()));
    }
    @Test void omittedDifficultyUsesEveryLevelAndCanGenerateWithNoBasicQuestions(){
        long c=point(0,"AnyLevel"),kp=point(c,"Mixed");Set<Long> expected=new HashSet<>();
        for(int i=0;i<3;i++)expected.add(questions.save(question(kp,"SINGLE",i%2+2)));
        RandomPaperRequest r=request(Collections.singletonList(c),Collections.singletonList(Collections.singletonList(kp)));r.setDifficulties(null);r.getTypes().get(0).setCount(3);r.getTypes().get(1).setCount(0);
        RandomPaperService.Plan plan=random.preview(r);assertTrue(plan.isFeasible());assertEquals(3,plan.getCells().get(0).getAvailable());
        PaperService.PaperVO paper=papers.detail(random.generate(r));assertEquals(expected,paper.getQuestions().stream().map(PaperService.PaperQuestionVO::getQuestionId).collect(Collectors.toSet()));
        assertTrue(paper.getPaper().getGenerationRule().contains("\"difficultyPolicy\":\"ANY\""));assertFalse(paper.getPaper().getGenerationRule().contains("\"difficulties\""));
    }
    @Test void obsoleteBasicOnlyAndZeroDifficultyWeightsDoNotRestrictNewPapers(){
        long c=point(0,"OldWeights"),kp=point(c,"HardOnly");questions.save(question(kp,"SINGLE",3));
        RandomPaperRequest r=request(Collections.singletonList(c),Collections.singletonList(Collections.singletonList(kp)));r.getTypes().get(0).setCount(1);r.getTypes().get(1).setCount(0);
        for(RandomPaperRequest.DifficultyRule d:r.getDifficulties())d.setWeight(0);
        assertTrue(random.preview(r).isFeasible());r.getDifficulties().get(0).setDifficulty(1);r.getDifficulties().get(0).setWeight(1);assertTrue(random.preview(r).isFeasible());assertNotNull(random.generate(r));
    }
    @Test void pooledShortageReportsRealCapacityAndNeverBorrowsOtherKnowledgeOrDisabledQuestions(){
        long c=point(0,"PooledShortage"),kp=point(c,"Requested"),other=point(c,"Other");
        questions.save(question(kp,"SINGLE",2));questions.save(question(kp,"SINGLE",3));questions.save(question(other,"SINGLE",1));
        long disabled=questions.save(question(kp,"SINGLE",1));jdbc.update("UPDATE question SET status=2 WHERE id=?",disabled);
        RandomPaperRequest r=request(Collections.singletonList(c),Collections.singletonList(Collections.singletonList(kp)));r.setDifficulties(null);r.getTypes().get(0).setCount(3);r.getTypes().get(1).setCount(0);
        RandomPaperService.Plan p=random.preview(r);assertFalse(p.isFeasible());assertEquals(2,p.getCells().get(0).getAvailable());assertTrue(p.getShortages().get(0).contains("需3题，现有2题"));assertFalse(p.getShortages().get(0).contains("难度"));assertThrows(com.exam.common.BizException.class,()->random.generate(r));
    }
    @Test void localShortageSupplementsSameTypeInsideSelectedKnowledgeAndOtherSelectedChapter(){
        long a=point(0,"Sparse"),a1=point(a,"A1"),a2=point(a,"A2"),b=point(0,"Extra"),b1=point(b,"B1");
        questions.save(question(a1,"SINGLE",1));for(int i=0;i<9;i++)questions.save(question(b1,"SINGLE",2));for(int i=0;i<4;i++)questions.save(question(a2,"FILL",3));
        RandomPaperRequest r=request(Arrays.asList(a,b),Arrays.asList(Arrays.asList(a1,a2),Collections.singletonList(b1)));
        RandomPaperService.Plan p=random.preview(r);assertTrue(p.isFeasible());assertFalse(p.getAdjustments().isEmpty());assertEquals(6,p.getCells().stream().filter(c->c.getQuestionType().equals("SINGLE")).mapToInt(RandomPaperService.Cell::getRequired).sum());
        PaperService.PaperVO paper=papers.detail(random.generate(r));assertEquals(10,paper.getQuestions().size());assertEquals(10,paper.getQuestions().stream().map(PaperService.PaperQuestionVO::getQuestionId).distinct().count());assertTrue(paper.getPaper().getGenerationRule().contains("SELECTED_SCOPE_SAME_TYPE"));
    }
    @Test void supplementationNeverUsesZeroWeightsUnselectedScopePrivateDisabledOrOtherTypes(){
        long a=point(0,"Scope"),leaf=point(a,"Chosen"),zero=point(a,"Zero"),outside=point(a,"Unselected");
        questions.save(question(leaf,"SINGLE",1));questions.save(question(leaf,"FILL",1));for(long kp:Arrays.asList(zero,outside))for(int i=0;i<5;i++)questions.save(question(kp,"SINGLE",1));
        long disabled=questions.save(question(leaf,"SINGLE",1));jdbc.update("UPDATE question SET status=2 WHERE id=?",disabled);
        RandomPaperRequest r=request(Collections.singletonList(a),Collections.singletonList(Arrays.asList(leaf,zero)));r.getChapters().get(0).getKnowledgePoints().get(1).setWeight(0);r.getTypes().get(0).setCount(2);r.getTypes().get(1).setCount(0);
        RandomPaperService.Plan p=random.preview(r);assertFalse(p.isFeasible());assertTrue(p.getShortages().get(0).contains("需2题，现有1题"));long n=jdbc.queryForObject("SELECT COUNT(*) FROM exam_paper",Long.class);assertThrows(com.exam.common.BizException.class,()->random.generate(r));assertEquals(n,jdbc.queryForObject("SELECT COUNT(*) FROM exam_paper",Long.class));
    }
    @Test void cappedAllocationKeepsWeightsWherePossibleAndRedistributesOnlyOverflow(){
        Map<String,Integer> weights=new LinkedHashMap<>();weights.put("a",1);weights.put("b",1);weights.put("c",0);Map<String,Integer> caps=new LinkedHashMap<>();caps.put("a",1);caps.put("b",10);caps.put("c",100);Map<String,Integer> r=RandomPaperService.allocateWithinCapacity(7,weights,caps);assertEquals(Map.of("a",1,"b",6,"c",0),r);assertEquals(Map.of("a",1,"b",10,"c",0),RandomPaperService.allocateWithinCapacity(100,weights,caps));
    }
    PaperSaveRequest manual(String kind){PaperSaveRequest r=new PaperSaveRequest();r.setPaperName("Manual "+UUID.randomUUID());r.setPassScore(BigDecimal.ZERO);PaperSaveRequest.Item i=new PaperSaveRequest.Item();QuestionSaveRequest q=question(0,kind,1);q.setPrimaryKnowledgePointId(null);i.setQuestion(q);i.setQuestionScore(new BigDecimal("10"));r.setQuestions(new ArrayList<>(Collections.singletonList(i)));return r;}
    @Test void manualPaperCreatesPrivateStandaloneQuestionWithoutKnowledgeAndCanReopenEdit(){
        PaperSaveRequest r=manual("FILL");long id=papers.save(r),qid=papersId(id);assertEquals("BANK_MANUAL",papers.detail(id).getPaper().getOrigin());assertEquals("PAPER",questions.detail(qid).getSourceType());assertEquals("PRIVATE",questions.detail(qid).getVisibility());assertTrue(questions.detail(qid).getKnowledgePointIds().isEmpty());
        PaperSaveRequest.Item item=new PaperSaveRequest.Item();item.setQuestionId(qid);item.setQuestionScore(new BigDecimal("12.50"));r.setId(id);r.setQuestions(Collections.singletonList(item));papers.save(r);assertEquals(new BigDecimal("12.50"),papers.detail(id).getPaper().getTotalScore());QuestionSaveRequest edit=question(0,"FILL",1);edit.setPrimaryKnowledgePointId(null);edit.setContent("Updated manual prompt");papers.editCopiedQuestion(id,qid,edit);assertEquals("Updated manual prompt",questions.detail(qid).getContent());
    }
    @Test void manualMixedBankAndInlineQuestionsKeepOrderAndDoNotChangeBank(){
        long c=point(0,"Manual"),kp=point(c,"Bank"),qid=questions.save(question(kp,"SINGLE",2));String before=jdbc.queryForMap("SELECT * FROM question WHERE id=?",qid).toString();PaperSaveRequest r=manual("COMMAND");r.getQuestions().get(0).getQuestion().setCorrectAnswer("ls -l");PaperSaveRequest.Item bank=new PaperSaveRequest.Item();bank.setQuestionId(qid);bank.setQuestionScore(new BigDecimal("2.25"));r.getQuestions().add(bank);long id=papers.save(r);assertEquals(2,papers.detail(id).getQuestions().size());assertEquals(qid,papers.detail(id).getQuestions().get(1).getQuestionId());assertEquals(before,jdbc.queryForMap("SELECT * FROM question WHERE id=?",qid).toString());assertThrows(com.exam.common.BizException.class,()->papers.editCopiedQuestion(id,qid,question(kp,"SINGLE",1)));
    }
    @Test void manualInvalidSecondQuestionRollsBackPaperFirstQuestionAndOptions(){
        long qs=jdbc.queryForObject("SELECT COUNT(*) FROM question",Long.class),ps=jdbc.queryForObject("SELECT COUNT(*) FROM exam_paper",Long.class),os=jdbc.queryForObject("SELECT COUNT(*) FROM question_option",Long.class);PaperSaveRequest r=manual("SINGLE");PaperSaveRequest.Item bad=manual("FILL").getQuestions().get(0);bad.getQuestion().setCorrectAnswer("");r.getQuestions().add(bad);assertThrows(com.exam.common.BizException.class,()->papers.save(r));assertEquals(qs,jdbc.queryForObject("SELECT COUNT(*) FROM question",Long.class));assertEquals(ps,jdbc.queryForObject("SELECT COUNT(*) FROM exam_paper",Long.class));assertEquals(os,jdbc.queryForObject("SELECT COUNT(*) FROM question_option",Long.class));
    }
    @Test void manualCannotOverwriteIdsDuplicateBankOrLinkPaperQuestionAcrossPapers(){
        PaperSaveRequest r=manual("FILL");r.getQuestions().get(0).getQuestion().setId(1L);assertThrows(com.exam.common.BizException.class,()->papers.save(r));long pid=papers.save(manual("FILL")),qid=papersId(pid);PaperSaveRequest other=manual("FILL");PaperSaveRequest.Item link=new PaperSaveRequest.Item();link.setQuestionId(qid);link.setQuestionScore(BigDecimal.ONE);other.getQuestions().add(link);assertThrows(com.exam.common.BizException.class,()->papers.save(other));
        long c=point(0,"Duplicate"),kp=point(c,"Bank"),b=questions.save(question(kp,"SINGLE",1));PaperSaveRequest dup=manual("FILL");PaperSaveRequest.Item i=new PaperSaveRequest.Item();i.setQuestionId(b);i.setQuestionScore(BigDecimal.ONE);dup.getQuestions().add(i);dup.getQuestions().add(i);assertThrows(com.exam.common.BizException.class,()->papers.save(dup));
    }
    CatalogService.TreeNode node(List<CatalogService.TreeNode> nodes,long id){
        for(CatalogService.TreeNode n:nodes){if(n.getId()==id)return n;CatalogService.TreeNode child=node(n.getChildren(),id);if(child!=null)return child;}return null;
    }
    @Test void knowledgeCountsShowOneChoiceTwoFillSevenEssayAndExcludeUnavailableSources(){
        long root=point(0,"Counts"),leaf=point(root,"网络无人值守批量装机"),other=point(root,"Other");long single=0;
        for(String type:Arrays.asList("SINGLE","FILL","ESSAY"))for(int i=0;i<(type.equals("SINGLE")?1:type.equals("FILL")?2:7);i++){long q=questions.save(question(leaf,type,i%3+1));if(type.equals("SINGLE"))single=q;}
        for(int status:Arrays.asList(0,2)){long q=questions.save(question(leaf,"FILL",1));jdbc.update("UPDATE question SET status=? WHERE id=?",status,q);}
        long imported=questions.save(question(leaf,"FILL",1));jdbc.update("UPDATE question SET source_type='PAPER' WHERE id=?",imported);
        long hidden=point(root,"Hidden");questions.save(question(hidden,"FILL",1));jdbc.update("UPDATE knowledge_point SET status=0 WHERE id=?",hidden);
        jdbc.update("INSERT INTO question_knowledge(question_id,knowledge_point_id,weight) VALUES (?,?,1)",single,other);
        String before=jdbc.queryForList("SELECT * FROM question ORDER BY id").toString();List<CatalogService.TreeNode> tree=catalog.knowledgeTree();CatalogService.TreeNode n=node(tree,leaf);
        assertEquals(10,n.getQuestionCount());assertEquals(1L,n.getQuestionTypeCounts().get("SINGLE"));assertEquals(2L,n.getQuestionTypeCounts().get("FILL"));assertEquals(7L,n.getQuestionTypeCounts().get("ESSAY"));assertEquals(n.getQuestionTypeCounts(),node(tree,root).getQuestionTypeCounts());assertEquals(0,node(tree,other).getQuestionCount());assertTrue(node(tree,other).getQuestionTypeCounts().isEmpty());assertEquals(before,jdbc.queryForList("SELECT * FROM question ORDER BY id").toString());
    }
    @Test void catalogCountsCoverAllSevenTypesAndMatchRandomPreviewCapacity(){
        RandomPaperRequest r=scoreRules(new int[]{1,1,1,1,1,1,1},new String[]{"1","2","3","4","5","6","79"},new BigDecimal("100"),new BigDecimal("70"));
        long leaf=r.getChapters().get(0).getKnowledgePoints().get(0).getKnowledgePointId();CatalogService.TreeNode n=node(catalog.knowledgeTree(),leaf);assertEquals(7,n.getQuestionCount());assertEquals(7,n.getQuestionTypeCounts().size());
        for(RandomPaperService.Cell c:random.preview(r).getCells())assertEquals(c.getAvailable(),n.getQuestionTypeCounts().get(c.getQuestionType()));
    }
    @Test void typeCountsHonorTeacherPrivateVisibilityAndOwnQuestions(){
        long root=point(0,"PrivateCounts"),leaf=point(root,"Leaf");QuestionSaveRequest publicQuestion=question(leaf,"FILL",1);questions.save(publicQuestion);
        QuestionSaveRequest privateQuestion=question(leaf,"ESSAY",2);privateQuestion.setVisibility("PRIVATE");questions.save(privateQuestion);
        com.exam.dto.UserSaveRequest user=new com.exam.dto.UserSaveRequest();String username="count"+UUID.randomUUID().toString().substring(0,10);user.setUsername(username);user.setRealName("Counter");user.setRole("TEACHER");user.setPassword("testing-password");user.setStatus(1);accounts.saveUser(user);long uid=jdbc.queryForObject("SELECT id FROM sys_user WHERE username=?",Long.class,username);
        OnlineExamIntegrationTest.as(new LoginUser(uid,null,username,"unused","Counter","TEACHER",true));QuestionSaveRequest own=question(leaf,"TERM",3);own.setVisibility("PRIVATE");questions.save(own);
        CatalogService.TreeNode n=node(catalog.knowledgeTree(),leaf);assertEquals(2,n.getQuestionCount());assertEquals(1L,n.getQuestionTypeCounts().get("FILL"));assertEquals(1L,n.getQuestionTypeCounts().get("TERM"));assertFalse(n.getQuestionTypeCounts().containsKey("ESSAY"));identity();assertEquals(3,node(catalog.knowledgeTree(),leaf).getQuestionCount());
    }
}
