package com.exam.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.exam.common.BizException;
import com.exam.dto.AnswerSaveRequest;
import com.exam.entity.Exam;
import com.exam.entity.ExamAnswer;
import com.exam.entity.ExamPaper;
import com.exam.entity.ExamPaperQuestion;
import com.exam.entity.ExamRecord;
import com.exam.entity.ExamStudent;
import com.exam.entity.Question;
import com.exam.entity.QuestionOption;
import com.exam.mapper.ExamAnswerMapper;
import com.exam.mapper.ExamMapper;
import com.exam.mapper.ExamPaperMapper;
import com.exam.mapper.ExamPaperQuestionMapper;
import com.exam.mapper.ExamRecordMapper;
import com.exam.mapper.ExamStudentMapper;
import com.exam.mapper.QuestionMapper;
import com.exam.mapper.QuestionOptionMapper;
import com.exam.security.SecurityUtils;
import com.exam.util.ScoreCalculator;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
/**
 * 学生考试主流程：开始（冻结题目快照）→ 保存答案 → 交卷评分。
 * 拉题接口不带正确答案；剩余时间用「开始时间 + 时长」与考试截止时间的较小值。
 */
public class StudentExamService {
    private final ExamMapper examMapper;
    private final ExamPaperMapper paperMapper;
    private final ExamPaperQuestionMapper paperQuestionMapper;
    private final ExamStudentMapper examStudentMapper;
    private final ExamRecordMapper recordMapper;
    private final ExamAnswerMapper answerMapper;
    private final QuestionMapper questionMapper;
    private final QuestionOptionMapper optionMapper;
    private final KnowledgeStatService knowledgeStatService;
    private final com.exam.mapper.ExamEventMapper eventMapper;
    private final com.fasterxml.jackson.databind.ObjectMapper json;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    private final com.exam.mapper.StudentMapper studentMapper;
    private final ExamAudienceService audience;

    public List<StudentExamVO> myExams() {
        Long studentId = SecurityUtils.requireStudentId();
        com.exam.entity.Student student=studentMapper.selectById(studentId);
        java.util.Set<Long> taken=recordMapper.selectList(new LambdaQueryWrapper<ExamRecord>().eq(ExamRecord::getStudentId,studentId)).stream().map(ExamRecord::getExamId).collect(Collectors.toSet());
        List<Exam> mine=examMapper.selectList(new LambdaQueryWrapper<Exam>().notIn(Exam::getStatus,"DRAFT","ARCHIVED","DELETED").orderByDesc(Exam::getId));
        List<StudentExamVO> list = new ArrayList<>();
        for (Exam exam : mine) {
            if(!taken.contains(exam.getId()) && !audience.eligible(exam.getId(),student)) continue;
            if (exam == null || "DRAFT".equals(exam.getStatus())) {
                continue;
            }
            StudentExamVO vo = new StudentExamVO();
            vo.setExamId(exam.getId());
            vo.setExamName(exam.getExamName());
            vo.setStartTime(exam.getStartTime());
            vo.setEndTime(exam.getEndTime());
            vo.setDurationMinutes(exam.getDurationMinutes());
            vo.setAntiCheatEnabled(exam.getAntiCheatEnabled());
            vo.setMaxSwitchCount(Integer.valueOf(1).equals(exam.getAntiCheatEnabled())?1:exam.getMaxSwitchCount());
            vo.setSwitchGraceSeconds(Integer.valueOf(1).equals(exam.getAntiCheatEnabled())?0:exam.getSwitchGraceSeconds());
            vo.setRuntimeStatus(ExamManageService.runtimeStatus(exam));
            vo.setExamStatus("NOT_STARTED");
            ExamRecord record = recordMapper.selectOne(new LambdaQueryWrapper<ExamRecord>()
                    .eq(ExamRecord::getExamId, exam.getId()).eq(ExamRecord::getStudentId, studentId));
            if (record != null) {
                vo.setRecordId(record.getId());
                vo.setRecordStatus(record.getRecordStatus());
                vo.setExamStatus("ANSWERING".equals(record.getRecordStatus())?"ANSWERING":"SUBMITTED");
                vo.setRemainingSeconds(remainingSeconds(exam, record));
                if ("FINISHED".equals(record.getRecordStatus()) && Integer.valueOf(1).equals(exam.getResultVisible())) {
                    vo.setTotalScore(record.getTotalScore());
                    vo.setPassed(record.getPassed());
                }
            }
            ExamPaper paper = paperMapper.selectById(exam.getPaperId());
            if (paper != null) {
                vo.setTotalPaperScore(paper.getTotalScore());
                vo.setPassScore(paper.getPassScore());
            }
            list.add(vo);
        }
        return list;
    }

    @Transactional
    /** 创建答卷、写入题目快照，返回题目（不含答案）和剩余秒数。 */
    public TakeVO start(Long examId) {
        Long studentId = SecurityUtils.requireStudentId();
        // Coordinate with account deletion before the first audience/profile read.
        jdbc.queryForObject("SELECT id FROM student WHERE id=? FOR UPDATE",Long.class,studentId);
        // Serialize start/publish/stop on the exam row; unique(exam_id,student_id) is the final guard.
        Exam exam = examMapper.selectForUpdate(examId);
        if (exam == null || "DRAFT".equals(exam.getStatus())) {
            throw new BizException("考试不存在");
        }
        ExamStudent es = examStudentMapper.selectOne(new LambdaQueryWrapper<ExamStudent>()
                .eq(ExamStudent::getExamId, examId).eq(ExamStudent::getStudentId, studentId));
        com.exam.entity.Student candidate=studentMapper.selectById(studentId);
        ExamRecord previous=recordMapper.selectOne(new LambdaQueryWrapper<ExamRecord>().eq(ExamRecord::getExamId,examId).eq(ExamRecord::getStudentId,studentId));
        if(previous==null && !audience.eligible(examId,candidate)) throw new BizException("你所在班级不在本场考试范围内");
        LocalDateTime now = LocalDateTime.now();
        if (now.isBefore(exam.getStartTime())) {
            throw new BizException("考试尚未开始");
        }
        if (!now.isBefore(exam.getEndTime()) || !"PUBLISHED".equals(exam.getStatus())) {
            throw new BizException("考试已结束");
        }
        ExamRecord record = recordMapper.selectOne(new LambdaQueryWrapper<ExamRecord>()
                .eq(ExamRecord::getExamId, examId).eq(ExamRecord::getStudentId, studentId));
        if(record!=null) record=recordMapper.selectForUpdate(record.getId());
        if (record != null && !"ANSWERING".equals(record.getRecordStatus())) {
            throw new BizException("本场考试已交卷");
        }
        if (record == null) {
            if(candidate.getPhone()==null || !candidate.getPhone().matches("1[3-9][0-9]{9}")) throw new BizException("考生手机号未完善，请联系管理员在学生管理中填写后再开考");
            record = new ExamRecord();
            record.setExamId(examId);
            record.setPaperId(exam.getPaperId());
            record.setStudentId(studentId);
            record.setStudentName(candidate.getName()); record.setStudentNo(candidate.getStudentNo());
            record.setStudentPhone(candidate.getPhone()); record.setStudentClassName(candidate.getClassName());
            record.setStartTime(now);
            record.setDeadline(deadline(exam, record));
            record.setLastHeartbeatAt(now);
            record.setSwitchCount(0);
            record.setObjectiveScore(BigDecimal.ZERO);
            record.setSubjectiveScore(BigDecimal.ZERO);
            record.setTotalScore(BigDecimal.ZERO);
            record.setPassed(0);
            record.setRecordStatus("ANSWERING");
            recordMapper.insert(record);
            createSnapshots(record);
            if(es==null) {
                es=new ExamStudent(); es.setExamId(examId); es.setStudentId(studentId); es.setExamStatus("ANSWERING"); examStudentMapper.insert(es);
            } else { es.setExamStatus("ANSWERING"); examStudentMapper.updateById(es); }
        }
        if (isExpired(exam, record)) {
            submitInternal(record, exam, "AUTO");
            record = recordMapper.selectById(record.getId());
        }
        return buildTakeVO(exam, record, false);
    }

    @Transactional
    public TakeVO questions(Long recordId) {
        ExamRecord record = requireOwnRecord(recordId);
        Exam exam = examMapper.selectById(record.getExamId());
        if ("ANSWERING".equals(record.getRecordStatus()) && isExpired(exam, record)) {
            submitInternal(record,exam,"AUTO"); record=recordMapper.selectById(recordId);
        }
        boolean review = !"ANSWERING".equals(record.getRecordStatus());
        return buildTakeVO(exam, record, review);
    }

    @Transactional
    /** 考试中保存答案；时间到则自动交卷。 */
    public void saveAnswers(Long recordId, List<AnswerSaveRequest> answers) {
        ExamRecord record = requireOwnRecord(recordId);
        if (!"ANSWERING".equals(record.getRecordStatus())) {
            throw new BizException("已交卷，不能再修改");
        }
        Exam exam = examMapper.selectById(record.getExamId());
        if (isExpired(exam, record)) {
            submitInternal(record, exam, "AUTO");
            return; // successful transaction must commit the automatic submission
        }
        saveAnswersQuiet(record, answers);
    }

    @Transactional
    /** 交卷：先锁状态防重复，客观题自动评分，有简答题则 MARKING，否则 FINISHED。 */
    public void submit(Long recordId, List<AnswerSaveRequest> answers) {
        ExamRecord record = requireOwnRecord(recordId);
        if (!"ANSWERING".equals(record.getRecordStatus())) {
            return; // idempotent: repeated/concurrent submission does not re-score or change answers
        }
        Exam exam = examMapper.selectById(record.getExamId());
        if (isExpired(exam, record)) { submitInternal(record,exam,"AUTO"); return; }
        long elapsed = Duration.between(record.getStartTime(), LocalDateTime.now()).toMinutes();
        if (exam.getAllowSubmitMinutes() != null && elapsed < exam.getAllowSubmitMinutes()) {
            throw new BizException("开考后 " + exam.getAllowSubmitMinutes() + " 分钟内不能交卷");
        }
        saveAnswersQuiet(record, answers);
        submitInternal(record, exam, "MANUAL");
    }

    @Transactional
    public ReviewVO review(Long recordId) {
        ExamRecord record = requireOwnRecord(recordId);
        Exam exam = examMapper.selectById(record.getExamId());
        if ("ANSWERING".equals(record.getRecordStatus())) {
            throw new BizException("考试尚未交卷");
        }
        ReviewVO vo = new ReviewVO();
        vo.setRecord(record);
        vo.setExamName(exam.getExamName());
        vo.setAnswerVisible(Integer.valueOf(1).equals(exam.getAnswerVisible()) && "FINISHED".equals(record.getRecordStatus()));
        vo.setMarking(!"FINISHED".equals(record.getRecordStatus()));
        vo.setResultVisible(Integer.valueOf(1).equals(exam.getResultVisible()) && "FINISHED".equals(record.getRecordStatus()));
        List<ExamAnswer> answers = answerMapper.selectList(new LambdaQueryWrapper<ExamAnswer>()
                .eq(ExamAnswer::getRecordId, recordId).orderByAsc(ExamAnswer::getId));
        List<ReviewQuestionVO> qs = new ArrayList<>();
        for (ExamAnswer a : answers) {
            ReviewQuestionVO q = new ReviewQuestionVO();
            q.setQuestionId(a.getQuestionId());
            q.setContent(a.getQuestionContentSnapshot());
            q.setContentImageIds(com.exam.util.QuestionExtras.ids(a.getContentImageIdsSnapshot()));
            q.setQuestionType(a.getQuestionTypeSnapshot());
            q.setStudentAnswer(a.getStudentAnswer());
            q.setQuestionScore(a.getQuestionScore());
            q.setScore(vo.isResultVisible() ? a.getScore() : null);
            q.setComment(vo.isResultVisible() ? a.getComment() : null);
            if (vo.isAnswerVisible()) {
                q.setCorrectAnswer(a.getCorrectAnswerSnapshot());
                q.setIsCorrect(a.getIsCorrect());
                q.setAnalysis(a.getAnalysisSnapshot());
                q.setAnalysisImageIds(com.exam.util.QuestionExtras.ids(a.getAnalysisImageIdsSnapshot()));
                if("COMMAND".equals(a.getQuestionTypeSnapshot()))q.setCommandRule(com.exam.util.QuestionExtras.rule(a.getCommandRuleSnapshot()));
            }
            q.setOptions(snapshotOptions(a, vo.isAnswerVisible()));
            qs.add(q);
        }
        vo.setQuestions(qs);
        if (!vo.isResultVisible()) {
            record.setTotalScore(null);
            record.setObjectiveScore(null);
            record.setSubjectiveScore(null);
            record.setPassed(null);
        }
        return vo;
    }

    private void saveAnswersQuiet(ExamRecord record, List<AnswerSaveRequest> answers) {
        if(answers==null || answers.isEmpty())return;
        if(answers.size()>1000)throw new BizException("单次答案数量过多");
        Map<Long,ExamAnswer> snapshots=answerMapper.selectList(new LambdaQueryWrapper<ExamAnswer>().eq(ExamAnswer::getRecordId,record.getId())).stream().collect(Collectors.toMap(ExamAnswer::getQuestionId,a->a));
        java.util.LinkedHashMap<Long,AnswerSaveRequest> unique=new java.util.LinkedHashMap<>();
        for(AnswerSaveRequest item:answers) {
            if(item==null || item.getQuestionId()==null || !snapshots.containsKey(item.getQuestionId()))throw new BizException("题目不属于此答卷");
            validateAnswer(item);unique.put(item.getQuestionId(),item);
        }
        List<Object[]> changes=new ArrayList<>();LocalDateTime now=LocalDateTime.now();
        for(AnswerSaveRequest item:unique.values()) {
            ExamAnswer old=snapshots.get(item.getQuestionId());Integer flagged=item.getFlagged()==null?old.getFlagged():item.getFlagged();
            if(!java.util.Objects.equals(old.getStudentAnswer(),item.getStudentAnswer()) || !java.util.Objects.equals(old.getFlagged(),flagged))
                changes.add(new Object[]{item.getStudentAnswer(),flagged,now,old.getId()});
        }
        if(!changes.isEmpty())jdbc.batchUpdate("UPDATE exam_answer SET student_answer=?,flagged=?,updated_at=? WHERE id=?",changes);
    }

    private void submitInternal(ExamRecord record, Exam exam, String submitType) {
        int rows = recordMapper.update(null, new LambdaUpdateWrapper<ExamRecord>()
                .eq(ExamRecord::getId, record.getId())
                .eq(ExamRecord::getRecordStatus, "ANSWERING")
                .set(ExamRecord::getRecordStatus, "SUBMITTED")
                .set(ExamRecord::getSubmitTime, LocalDateTime.now())
                .set(ExamRecord::getSubmitType, submitType));
        if (rows == 0) {
            return;
        }
        List<ExamAnswer> answers = answerMapper.selectList(new LambdaQueryWrapper<ExamAnswer>()
                .eq(ExamAnswer::getRecordId, record.getId()));
        BigDecimal objective = BigDecimal.ZERO;
        boolean hasManual = false;
        for (ExamAnswer answer : answers) {
            String type = answer.getQuestionTypeSnapshot();
            // 未提交的旧答卷也采用当前策略；已提交历史答卷永不重写策略。
            if (answer.getManualReviewRequired() == null) {
                answer.setManualReviewRequired(ScoreCalculator.isSubjective(type) ? 1 : 0);
                answerMapper.updateById(answer);
            }
            if (com.exam.util.ManualReview.required(answer)) {
                hasManual = true;
                continue;
            }
            boolean ok = "COMMAND".equalsIgnoreCase(type) ? com.exam.util.QuestionExtras.matchCommand(answer.getStudentAnswer(),answer.getCorrectAnswerSnapshot(),answer.getCommandRuleSnapshot()) : ScoreCalculator.match(type, answer.getStudentAnswer(), answer.getCorrectAnswerSnapshot());
            answer.setIsCorrect(ok ? 1 : 0);
            answer.setScore(ok ? answer.getQuestionScore() : BigDecimal.ZERO);
            answerMapper.updateById(answer);
            objective = objective.add(answer.getScore());
        }
        ExamRecord latest = recordMapper.selectById(record.getId());
        latest.setObjectiveScore(objective);
        ExamStudent es = examStudentMapper.selectOne(new LambdaQueryWrapper<ExamStudent>()
                .eq(ExamStudent::getExamId, exam.getId()).eq(ExamStudent::getStudentId, record.getStudentId()));
        if (es != null) {
            es.setExamStatus("SUBMITTED");
            examStudentMapper.updateById(es);
        }
        if (hasManual) {
            latest.setRecordStatus("MARKING");
            recordMapper.updateById(latest);
        } else {
            finishRecord(latest, exam, BigDecimal.ZERO);
        }
    }

    /** 阅卷结束或无人工题时：写总分、是否及格，并重算该生知识点掌握度。 */
    public void finishRecord(ExamRecord record, Exam exam, BigDecimal subjective) {
        // Serialize final statistics for the same learner even when different exams finish concurrently.
        jdbc.queryForObject("SELECT id FROM student WHERE id=? FOR UPDATE",Long.class,record.getStudentId());
        ExamPaper paper = paperMapper.selectById(record.getPaperId());
        record.setSubjectiveScore(subjective);
        record.setTotalScore(record.getObjectiveScore().add(subjective));
        record.setPassed(record.getTotalScore().compareTo(paper.getPassScore()) >= 0 ? 1 : 0);
        record.setRecordStatus("FINISHED");
        recordMapper.updateById(record);
        knowledgeStatService.recalcStudent(record.getStudentId());
    }

    private void createSnapshots(ExamRecord record) {
        List<ExamPaperQuestion> items = paperQuestionMapper.selectList(
                new LambdaQueryWrapper<ExamPaperQuestion>().eq(ExamPaperQuestion::getPaperId, record.getPaperId())
                        .orderByAsc(ExamPaperQuestion::getSortNo));
        LocalDateTime now = LocalDateTime.now();
        for (ExamPaperQuestion item : items) {
            Question q = questionMapper.selectById(item.getQuestionId());
            ExamAnswer answer = new ExamAnswer();
            answer.setRecordId(record.getId());
            answer.setQuestionId(item.getQuestionId());
            answer.setQuestionContentSnapshot(q.getContent());
            answer.setCorrectAnswerSnapshot(q.getCorrectAnswer());
            answer.setQuestionTypeSnapshot(q.getQuestionType());
            answer.setManualReviewRequired(ScoreCalculator.isSubjective(q.getQuestionType()) ? 1 : 0);
            answer.setAnalysisSnapshot(q.getAnalysis());
            answer.setCommandRuleSnapshot(q.getCommandRule());
            answer.setContentImageIdsSnapshot(q.getContentImageIds());
            answer.setAnalysisImageIdsSnapshot(q.getAnalysisImageIds());
            try { answer.setOptionsSnapshot(json.writeValueAsString(safeOptions(q.getId(),true))); }
            catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new IllegalStateException(e); }
            answer.setQuestionScore(item.getQuestionScore());
            answer.setScore(BigDecimal.ZERO);
            answer.setFlagged(0);
            answer.setUpdatedAt(now);
            answerMapper.insert(answer);
        }
    }

    private TakeVO buildSessionVO(Exam exam, ExamRecord record) {
        TakeVO vo = new TakeVO();
        vo.setRecordId(record.getId());
        vo.setExamId(exam.getId());
        vo.setExamName(exam.getExamName());
        vo.setStudentName(record.getStudentName()); vo.setStudentNo(record.getStudentNo());
        vo.setPhone(record.getStudentPhone()); vo.setClassName(record.getStudentClassName());
        vo.setRecordStatus(record.getRecordStatus());
        vo.setRemainingSeconds(Math.max(0, remainingSeconds(exam, record)));
        vo.setServerTime(LocalDateTime.now());
        vo.setDurationMinutes(exam.getDurationMinutes());
        vo.setDeadline(deadline(exam,record));
        vo.setAntiCheatEnabled(exam.getAntiCheatEnabled());
        vo.setMaxSwitchCount(Integer.valueOf(1).equals(exam.getAntiCheatEnabled())?1:exam.getMaxSwitchCount());
        vo.setSwitchGraceSeconds(Integer.valueOf(1).equals(exam.getAntiCheatEnabled())?0:exam.getSwitchGraceSeconds());
        vo.setSwitchCount(record.getSwitchCount()==null?0:record.getSwitchCount());
        vo.setSubmitType(record.getSubmitType());
        vo.setCountedEventIds(eventMapper.selectList(new LambdaQueryWrapper<com.exam.entity.ExamEvent>()
                .eq(com.exam.entity.ExamEvent::getRecordId,record.getId()).eq(com.exam.entity.ExamEvent::getCounted,1))
                .stream().map(com.exam.entity.ExamEvent::getEventId).collect(Collectors.toList()));
        return vo;
    }

    private TakeVO buildTakeVO(Exam exam, ExamRecord record, boolean review) {
        TakeVO vo=buildSessionVO(exam,record);
        List<ExamAnswer> answers = answerMapper.selectList(new LambdaQueryWrapper<ExamAnswer>()
                .eq(ExamAnswer::getRecordId, record.getId()).orderByAsc(ExamAnswer::getId));
        List<TakeQuestionVO> qs = new ArrayList<>();
        int no = 1;
        for (ExamAnswer a : answers) {
            TakeQuestionVO q = new TakeQuestionVO();
            q.setQuestionId(a.getQuestionId());
            q.setSeq(no++);
            q.setContent(a.getQuestionContentSnapshot());
            q.setContentImageIds(com.exam.util.QuestionExtras.ids(a.getContentImageIdsSnapshot()));
            q.setQuestionType(a.getQuestionTypeSnapshot());
            q.setQuestionScore(a.getQuestionScore());
            q.setStudentAnswer(a.getStudentAnswer());
            q.setFlagged(a.getFlagged());
            q.setOptions(snapshotOptions(a, review && "FINISHED".equals(record.getRecordStatus()) && Integer.valueOf(1).equals(exam.getAnswerVisible())));
            qs.add(q);
        }
        vo.setQuestions(qs);
        return vo;
    }

    private List<Map<String, Object>> safeOptions(Long questionId, boolean showCorrect) {
        List<QuestionOption> options = optionMapper.selectList(new LambdaQueryWrapper<QuestionOption>()
                .eq(QuestionOption::getQuestionId, questionId).orderByAsc(QuestionOption::getSortNo));
        List<Map<String, Object>> list = new ArrayList<>();
        for (QuestionOption o : options) {
            java.util.HashMap<String, Object> m = new java.util.HashMap<>();
            m.put("optionKey", o.getOptionKey());
            m.put("optionContent", o.getOptionContent());
            m.put("imageIds",o.getImageIds());
            if (showCorrect) {
                m.put("isCorrect", o.getIsCorrect());
            }
            list.add(m);
        }
        return list;
    }

    public static LocalDateTime deadline(Exam exam, ExamRecord record) {
        if(record.getDeadline()!=null) return record.getDeadline();
        LocalDateTime byDuration = record.getStartTime().plusMinutes(exam.getDurationMinutes());
        return byDuration.isBefore(exam.getEndTime()) ? byDuration : exam.getEndTime();
    }

    private long remainingSeconds(Exam exam, ExamRecord record) {
        return Math.max(0,Duration.between(LocalDateTime.now(),deadline(exam,record)).getSeconds());
    }

    private boolean isExpired(Exam exam, ExamRecord record) {
        return !LocalDateTime.now().isBefore(deadline(exam,record)) || !"PUBLISHED".equals(exam.getStatus());
    }

    private List<Map<String,Object>> snapshotOptions(ExamAnswer answer, boolean showCorrect) {
        if(answer.getOptionsSnapshot()==null) return safeOptions(answer.getQuestionId(),showCorrect);
        try {
            List<Map<String,Object>> result=json.readValue(answer.getOptionsSnapshot(), new com.fasterxml.jackson.core.type.TypeReference<List<Map<String,Object>>>(){});
            if(!showCorrect) result.forEach(o->o.remove("isCorrect"));
            return result;
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new IllegalStateException(e); }
    }

    public void requireMedia(Long recordId,String imageId) {
        ExamRecord record=requireOwnRecord(recordId);
        Exam exam=examMapper.selectById(record.getExamId());
        boolean showAnalysis="FINISHED".equals(record.getRecordStatus()) && Integer.valueOf(1).equals(exam.getAnswerVisible());
        List<ExamAnswer> answers=answerMapper.selectList(new LambdaQueryWrapper<ExamAnswer>().eq(ExamAnswer::getRecordId,recordId));
        for(ExamAnswer a:answers) {
            if(QuestionMediaService.contains(a.getContentImageIdsSnapshot(),imageId) || (showAnalysis && QuestionMediaService.contains(a.getAnalysisImageIdsSnapshot(),imageId)))return;
            for(Map<String,Object> o:snapshotOptions(a,false))if(o.get("imageIds") instanceof List && ((List<?>)o.get("imageIds")).contains(imageId))return;
        }
        throw new BizException(404,"图片不存在或当前不可查看");
    }

    private void validateAnswer(AnswerSaveRequest item) {
        if(item.getStudentAnswer()!=null && item.getStudentAnswer().length()>20000) throw new BizException("单题答案不能超过20000字");
        if(item.getFlagged()!=null && item.getFlagged()!=0 && item.getFlagged()!=1) throw new BizException("标记参数错误");
    }

    @Transactional
    public void expireRecord(Long recordId) {
        ExamRecord record=recordMapper.selectForUpdate(recordId);
        if(record==null || !"ANSWERING".equals(record.getRecordStatus())) return;
        Exam exam=examMapper.selectById(record.getExamId());
        if(isExpired(exam,record)) submitInternal(record,exam,"AUTO");
    }

    @Transactional
    public void forceSubmit(Long recordId, Long examId, String reason) {
        ExamRecord record=recordMapper.selectForUpdate(recordId);
        if(record==null || !record.getExamId().equals(examId)) throw new BizException("答卷不存在");
        if("ANSWERING".equals(record.getRecordStatus())) submitInternal(record,examMapper.selectById(examId),reason);
    }

    @Transactional
    public TakeVO heartbeat(Long recordId) {
        ExamRecord record=requireOwnRecord(recordId);
        Exam exam=examMapper.selectById(record.getExamId());
        if("ANSWERING".equals(record.getRecordStatus())) {
            record.setLastHeartbeatAt(LocalDateTime.now()); recordMapper.updateById(record);
            if(isExpired(exam,record)) submitInternal(record,exam,"AUTO");
            else settleAwayEvents(record,exam);
            record=recordMapper.selectById(recordId);
        }
        return buildSessionVO(exam,record);
    }

    @Transactional
    public TakeVO event(Long recordId, com.exam.dto.ExamEventRequest req) {
        ExamRecord record=requireOwnRecord(recordId);
        Exam exam=examMapper.selectById(record.getExamId());
        com.exam.entity.ExamEvent event=eventMapper.selectOne(new LambdaQueryWrapper<com.exam.entity.ExamEvent>()
                .eq(com.exam.entity.ExamEvent::getRecordId,recordId).eq(com.exam.entity.ExamEvent::getEventId,req.getEventId()));
        boolean returning="SCREEN_RETURN".equals(req.getEventType());
        boolean wasOpen=event!=null && "SCREEN_LEAVE".equals(event.getEventType());
        // A return may complete audit duration after the scheduler has already submitted this paper.
        if(event!=null && returning) {
            event.setHiddenSeconds(Math.max(event.getHiddenSeconds()==null?0:event.getHiddenSeconds(),req.getHiddenSeconds()==null?0:req.getHiddenSeconds()));
            event.setEventType("SCREEN_SWITCH"); eventMapper.updateById(event);
        }
        if(!"ANSWERING".equals(record.getRecordStatus())) return buildSessionVO(exam,record);
        if(isExpired(exam,record)) {
            submitInternal(record,exam,"AUTO"); return buildSessionVO(exam,recordMapper.selectById(recordId));
        }
        // No dependency on a separate, possibly slow autosave HTTP request.
        if(event==null) saveAnswersQuiet(record,req.getAnswers());
        boolean leave="SCREEN_LEAVE".equals(req.getEventType());
        int grace=0; // One warning is allowed; the second distinct departure submits.
        if(event==null) {
            event=new com.exam.entity.ExamEvent();
            event.setRecordId(recordId); event.setEventId(req.getEventId());
            event.setEventType(leave?"SCREEN_LEAVE":"SCREEN_SWITCH");
            event.setHiddenSeconds(req.getHiddenSeconds()==null?0:req.getHiddenSeconds());
            event.setCounted(0); event.setCreatedAt(LocalDateTime.now()); eventMapper.insert(event);
            if(Integer.valueOf(1).equals(exam.getAntiCheatEnabled())) countAwayEvent(record,exam,event);
        } else if((!leave && "SCREEN_LEAVE".equals(event.getEventType())) || (returning && wasOpen)) {
            // A retry or a late LEAVE must never reopen an already completed short episode.
            event.setHiddenSeconds(Math.max(event.getHiddenSeconds()==null?0:event.getHiddenSeconds(),req.getHiddenSeconds()==null?0:req.getHiddenSeconds()));
            eventMapper.updateById(event);
            if(Integer.valueOf(1).equals(exam.getAntiCheatEnabled())) countAwayEvent(record,exam,event);
        }
        return buildSessionVO(exam,recordMapper.selectById(recordId));
    }

    private void countAwayEvent(ExamRecord record,Exam exam,com.exam.entity.ExamEvent event) {
        if(!"ANSWERING".equals(record.getRecordStatus())) return;
        if(!Integer.valueOf(1).equals(event.getCounted())) {
            event.setCounted(1); eventMapper.updateById(event);
            record.setSwitchCount((record.getSwitchCount()==null?0:record.getSwitchCount())+1); recordMapper.updateById(record);
        }
        if(record.getSwitchCount()>=2) { submitInternal(record,exam,"CHEAT_LIMIT"); record.setRecordStatus("SUBMITTED"); }
    }

    private void settleAwayEvents(ExamRecord record,Exam exam) {
        if(!Integer.valueOf(1).equals(exam.getAntiCheatEnabled())) return;
        int grace=0; // One warning is allowed; the second distinct departure submits.
        LocalDateTime now=LocalDateTime.now();
        for(com.exam.entity.ExamEvent event:eventMapper.selectList(new LambdaQueryWrapper<com.exam.entity.ExamEvent>()
                .eq(com.exam.entity.ExamEvent::getRecordId,record.getId()).eq(com.exam.entity.ExamEvent::getEventType,"SCREEN_LEAVE")
                .eq(com.exam.entity.ExamEvent::getCounted,0).orderByAsc(com.exam.entity.ExamEvent::getId))) {
            long seconds=Duration.between(event.getCreatedAt(),now).getSeconds();
            if(seconds>=grace) {
                event.setHiddenSeconds((int)Math.min(86400,Math.max(0,seconds))); countAwayEvent(record,exam,event);
                if(!"ANSWERING".equals(record.getRecordStatus())) break;
            }
        }
    }

    @Transactional
    public void settleAwayRecord(Long recordId) {
        ExamRecord record=recordMapper.selectForUpdate(recordId);
        if(record==null || !"ANSWERING".equals(record.getRecordStatus())) return;
        Exam exam=examMapper.selectById(record.getExamId());
        if(isExpired(exam,record)) submitInternal(record,exam,"AUTO");
        else settleAwayEvents(record,exam);
    }

    private ExamRecord requireOwnRecord(Long recordId) {
        ExamRecord record = recordMapper.selectForUpdate(recordId);
        if (record == null || !record.getStudentId().equals(SecurityUtils.requireStudentId())) {
            throw new BizException("答卷不存在");
        }
        return record;
    }

    @Data
    public static class StudentExamVO {
        private Long examId;
        private Long recordId;
        private String examName;
        private LocalDateTime startTime;
        private LocalDateTime endTime;
        private Integer durationMinutes;
        private Integer antiCheatEnabled;
        private Integer maxSwitchCount;
        private Integer switchGraceSeconds;
        private String runtimeStatus;
        private String examStatus;
        private String recordStatus;
        private Long remainingSeconds;
        private BigDecimal totalScore;
        private Integer passed;
        private BigDecimal totalPaperScore;
        private BigDecimal passScore;
    }

    @Data
    public static class TakeVO {
        private String studentName;
        private String studentNo;
        private String phone;
        private String className;
        private LocalDateTime deadline;
        private Integer antiCheatEnabled;
        private Integer maxSwitchCount;
        private Integer switchGraceSeconds;
        private Integer switchCount;
        private String submitType;
        private Long recordId;
        private Long examId;
        private String examName;
        private String recordStatus;
        private long remainingSeconds;
        private LocalDateTime serverTime;
        private Integer durationMinutes;
        private List<TakeQuestionVO> questions;
        private List<String> countedEventIds;
    }

    @Data
    public static class TakeQuestionVO {
        private Long questionId;
        private Integer seq;
        private String content;
        private List<String> contentImageIds;
        private String questionType;
        private BigDecimal questionScore;
        private String studentAnswer;
        private Integer flagged;
        private List<Map<String, Object>> options;
    }

    @Data
    public static class ReviewVO {
        private ExamRecord record;
        private String examName;
        private boolean answerVisible;
        private boolean resultVisible;
        private boolean marking;
        private List<ReviewQuestionVO> questions;
    }

    @Data
    public static class ReviewQuestionVO {
        private Long questionId;
        private String content;
        private List<String> contentImageIds;
        private String questionType;
        private String studentAnswer;
        private String correctAnswer;
        private String analysis;
        private List<String> analysisImageIds;
        private com.exam.util.QuestionExtras.CommandRule commandRule;
        private BigDecimal questionScore;
        private BigDecimal score;
        private Integer isCorrect;
        private String comment;
        private List<Map<String, Object>> options;
    }
}
