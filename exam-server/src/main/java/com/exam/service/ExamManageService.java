package com.exam.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.exam.common.BizException;
import com.exam.common.PageResult;
import com.exam.dto.ExamSaveRequest;
import com.exam.entity.Exam;
import com.exam.entity.ExamPaper;
import com.exam.entity.ExamRecord;
import com.exam.entity.ExamStudent;
import com.exam.entity.Student;
import com.exam.entity.SysOperLog;
import com.exam.mapper.ExamMapper;
import com.exam.mapper.ExamPaperMapper;
import com.exam.mapper.ExamRecordMapper;
import com.exam.mapper.ExamStudentMapper;
import com.exam.mapper.StudentMapper;
import com.exam.mapper.SysOperLogMapper;
import com.exam.security.SecurityUtils;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
/** 考试任务：草稿可改，发布后指定考生可见；runtimeStatus 按当前时间计算未开始/进行中/已结束。 */
public class ExamManageService {
    private final ExamMapper examMapper;
    private final ExamPaperMapper paperMapper;
    private final ExamStudentMapper examStudentMapper;
    private final ExamRecordMapper recordMapper;
    private final StudentMapper studentMapper;
    private final OperLogService operLogService;
    private final SysOperLogMapper logMapper;
    private final com.exam.mapper.ExamPaperQuestionMapper paperQuestionMapper;
    private final com.exam.mapper.QuestionMapper questionMapper;
    private final com.exam.mapper.ExamEventMapper eventMapper;
    private final StudentExamService studentExamService;
    private final ExamAudienceService audience;
    private final com.exam.mapper.ExamClassMapper examClassMapper;
    private final SchoolClassService schoolClassService;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    private final ArchivedAudienceService archivedAudience;

    public PageResult<ExamVO> page(long page, long size, String keyword, String status) {
        LambdaQueryWrapper<Exam> w = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            w.like(Exam::getExamName, keyword);
        }
        if (StringUtils.hasText(status)) {
            w.eq(Exam::getStatus, status);
        } else w.notIn(Exam::getStatus,"ARCHIVED","DELETED");
        if (!SecurityUtils.isAdmin()) {
            w.eq(Exam::getCreatedBy, SecurityUtils.requireUser().getUserId());
        }
        w.orderByDesc(Exam::getId);
        Page<Exam> p = examMapper.selectPage(new Page<>(page, size), w);
        List<ExamVO> records = p.getRecords().stream().map(this::toVO).collect(Collectors.toList());
        return PageResult.of(p.getTotal(), records);
    }

    public ExamVO detail(Long id) {
        Exam exam = requireExam(id);
        ExamVO vo = toVO(exam);
        List<ExamStudent> list = examStudentMapper.selectList(
                new LambdaQueryWrapper<ExamStudent>().eq(ExamStudent::getExamId, id));
        vo.setStudentIds(list.stream().map(ExamStudent::getStudentId).collect(Collectors.toList()));
        vo.setClassIds(audience.classIds(id));
        return vo;
    }

    @Transactional
    public Long save(ExamSaveRequest req) {
        if(req.getClassIds()==null || req.getClassIds().isEmpty()) throw new BizException("请至少指定一个班级");
        for(Long classId:req.getClassIds()) schoolClassService.requireActive(classId);
        if(!StringUtils.hasText(req.getExamName()) || req.getExamName().length()>200) throw new BizException("请填写200字内考试名称");
        if(req.getDurationMinutes()==null || req.getDurationMinutes()<1 || req.getDurationMinutes()>1440) throw new BizException("考试时长须为1至1440分钟");
        if(req.getAllowSubmitMinutes()!=null && (req.getAllowSubmitMinutes()<0 || req.getAllowSubmitMinutes()>req.getDurationMinutes())) throw new BizException("最早交卷时间超出考试时长");
        for(Integer flag: new Integer[]{req.getAnswerVisible(),req.getResultVisible(),req.getAntiCheatEnabled()}) {
            if(flag!=null && flag!=0 && flag!=1) throw new BizException("开关配置只能为0或1");
        }
        if(req.getMaxSwitchCount()!=null && (req.getMaxSwitchCount()<0 || req.getMaxSwitchCount()>1000)) throw new BizException("允许切屏次数须为0至1000");
        if(req.getSwitchGraceSeconds()!=null && (req.getSwitchGraceSeconds()<0 || req.getSwitchGraceSeconds()>60)) throw new BizException("切屏宽限须为0至60秒");
        if (req.getStartTime() == null || req.getEndTime() == null || !req.getEndTime().isAfter(req.getStartTime())) {
            throw new BizException("请设置正确的考试时间");
        }
        ExamPaper paper = paperMapper.selectById(req.getPaperId());
        if (paper == null || !Integer.valueOf(1).equals(paper.getStatus())) {
            throw new BizException("试卷不存在");
        }
        requireOwner(paper.getCreatedBy());
        LocalDateTime now = LocalDateTime.now();
        Exam exam = req.getId() == null ? new Exam() : lockExam(req.getId());
        if (exam == null) {
            throw new BizException("考试不存在");
        }
        if (req.getId() != null && !"DRAFT".equals(exam.getStatus())) {
            throw new BizException("已发布的考试不能直接修改，请停止后再调整或复制新考试");
        }
        exam.setExamName(req.getExamName());
        exam.setPaperId(req.getPaperId());
        exam.setStartTime(req.getStartTime());
        exam.setEndTime(req.getEndTime());
        exam.setDurationMinutes(req.getDurationMinutes());
        exam.setAllowSubmitMinutes(req.getAllowSubmitMinutes() == null ? 0 : req.getAllowSubmitMinutes());
        exam.setResultVisible(req.getResultVisible() == null ? 1 : req.getResultVisible());
        exam.setAnswerVisible(req.getAnswerVisible() == null ? 0 : req.getAnswerVisible());
        exam.setAntiCheatEnabled(req.getAntiCheatEnabled()==null?1:req.getAntiCheatEnabled());
        exam.setMaxSwitchCount(1);
        exam.setSwitchGraceSeconds(0);
        if (req.getId() == null) {
            exam.setStatus("DRAFT");
            exam.setCreatedBy(SecurityUtils.requireUser().getUserId());
            exam.setCreatedAt(now);
            examMapper.insert(exam);
        } else {
            examMapper.updateById(exam);
            examStudentMapper.delete(new LambdaQueryWrapper<ExamStudent>().eq(ExamStudent::getExamId, exam.getId()));
        }
        examClassMapper.delete(new LambdaQueryWrapper<com.exam.entity.ExamClass>().eq(com.exam.entity.ExamClass::getExamId,exam.getId()));
        for(Long classId:new java.util.LinkedHashSet<>(req.getClassIds())) {
            com.exam.entity.ExamClass link=new com.exam.entity.ExamClass(); link.setExamId(exam.getId()); link.setClassId(classId); examClassMapper.insert(link);
        }
        return exam.getId();
    }

    @Transactional
    public void publish(Long id) {
        Exam exam = lockExam(id);
        if(!"DRAFT".equals(exam.getStatus())) throw new BizException("只有草稿考试可以发布");
        if(!exam.getEndTime().isAfter(LocalDateTime.now())) throw new BizException("考试结束时间已过");
        jdbc.queryForList("SELECT id FROM exam_paper WHERE id=? FOR UPDATE",exam.getPaperId());
        ExamPaper paper=paperMapper.selectById(exam.getPaperId());
        if(paper==null || !Integer.valueOf(1).equals(paper.getStatus())) throw new BizException("试卷已失效");
        List<com.exam.entity.ExamPaperQuestion> questions=paperQuestionMapper.selectList(new LambdaQueryWrapper<com.exam.entity.ExamPaperQuestion>().eq(com.exam.entity.ExamPaperQuestion::getPaperId,paper.getId()));
        if(questions.isEmpty() || paper.getTotalScore()==null || paper.getTotalScore().signum()<=0 || paper.getPassScore()==null || paper.getPassScore().signum()<0 || paper.getPassScore().compareTo(paper.getTotalScore())>0) throw new BizException("试卷题目或分值配置无效");
        for(com.exam.entity.ExamPaperQuestion item:questions) {
            jdbc.queryForList("SELECT id FROM question WHERE id=? FOR UPDATE",item.getQuestionId());
            com.exam.entity.Question q=questionMapper.selectById(item.getQuestionId());
            if(q==null || !Integer.valueOf(1).equals(q.getStatus()) || item.getQuestionScore()==null || item.getQuestionScore().signum()<=0) throw new BizException("存在无效题目或分值");
        }
        for(Long classId:audience.classIds(id)) schoolClassService.requireActive(classId);
        if (audience.participants(id).isEmpty()) throw new BizException("指定班级暂无可参加考试的学生");
        exam.setStatus("PUBLISHED");
        examMapper.updateById(exam);
        operLogService.log("发布考试", exam.getExamName());
    }

    @Transactional
    public void stop(Long id) {
        Exam exam = lockExam(id);
        if("ARCHIVED".equals(exam.getStatus())||"DELETED".equals(exam.getStatus()))throw new BizException(409,"请先恢复回收站或归档考试");
        if("FINISHED".equals(exam.getStatus()))return;
        if(!"PUBLISHED".equals(exam.getStatus()))throw new BizException(409,"仅已发布考试可停止");
        exam.setStatus("FINISHED");
        exam.setStoppedAt(LocalDateTime.now());
        examMapper.updateById(exam);
        collectAnswering(id,"FORCED");
        operLogService.log("停止考试", exam.getExamName());
    }

    public Exam requireExam(Long id) {
        Exam exam = examMapper.selectById(id);
        if (exam == null) {
            throw new BizException("考试不存在");
        }
        requireOwner(exam.getCreatedBy());
        return exam;
    }

    private Exam lockExam(Long id) {
        Exam exam=examMapper.selectForUpdate(id);
        if(exam==null) throw new BizException("考试不存在"); requireOwner(exam.getCreatedBy()); return exam;
    }

    private void requireOwner(Long createdBy) {
        if(!SecurityUtils.isAdmin() && !java.util.Objects.equals(createdBy,SecurityUtils.requireUser().getUserId())) throw new BizException(403,"没有权限操作其他教师的考试或试卷");
    }

    @Transactional
    public void unpublish(Long id) {
        Exam exam=lockExam(id);
        if("ARCHIVED".equals(exam.getStatus())||"DELETED".equals(exam.getStatus()))throw new BizException(409,"请先恢复回收站或归档考试");
        if("DRAFT".equals(exam.getStatus())) return;
        if(recordMapper.selectCount(new LambdaQueryWrapper<ExamRecord>().eq(ExamRecord::getExamId,id))==0) exam.setStatus("DRAFT");
        else { exam.setStatus("FINISHED"); collectAnswering(id,"UNPUBLISHED"); }
        examMapper.updateById(exam);
        operLogService.log("下架考试",exam.getExamName());
    }

    private void collectAnswering(Long examId,String reason) {
        for(ExamRecord r:recordMapper.selectList(new LambdaQueryWrapper<ExamRecord>().eq(ExamRecord::getExamId,examId).eq(ExamRecord::getRecordStatus,"ANSWERING"))) studentExamService.forceSubmit(r.getId(),examId,reason);
    }

    @Transactional public void archive(Long id) {
        Exam exam=lockExam(id);if("ARCHIVED".equals(exam.getStatus()))return;
        if("DELETED".equals(exam.getStatus()))throw new BizException(409,"请先从回收站恢复考试");
        if("PUBLISHED".equals(exam.getStatus())&&exam.getEndTime().isAfter(LocalDateTime.now()))throw new BizException("请先停止或下架未结束的考试，再归档");
        if(recordMapper.selectCount(new LambdaQueryWrapper<ExamRecord>().eq(ExamRecord::getExamId,id).eq(ExamRecord::getRecordStatus,"ANSWERING"))>0)throw new BizException("仍有正在作答的答卷，不能归档");
        jdbc.update("DELETE FROM exam_archive WHERE exam_id=?",id);
        jdbc.update("INSERT INTO exam_archive(exam_id,previous_status,archived_by,archived_at) VALUES (?,?,?,CURRENT_TIMESTAMP)",id,"DRAFT".equals(exam.getStatus())?"DRAFT":"FINISHED",SecurityUtils.requireUser().getUserId());
        archivedAudience.release(id);
        exam.setStatus("ARCHIVED");examMapper.updateById(exam);operLogService.log("归档考试","examId="+id+"; "+exam.getExamName());
    }
    @Transactional public void releaseAudience(Long id) {
        Exam exam=lockExam(id);
        if(!"ARCHIVED".equals(exam.getStatus()))throw new BizException(409,"仅已归档考试可释放实时名单");
        archivedAudience.release(id);operLogService.log("释放归档考试名单","examId="+id);
    }
    @Transactional public void restore(Long id) {
        Exam exam=lockExam(id);if(!"ARCHIVED".equals(exam.getStatus()))throw new BizException("考试未归档");
        List<String> previous=jdbc.queryForList("SELECT previous_status FROM exam_archive WHERE exam_id=?",String.class,id);
        archivedAudience.restore(id);
        exam.setStatus(previous.isEmpty()?"FINISHED":previous.get(0));examMapper.updateById(exam);jdbc.update("DELETE FROM exam_archive WHERE exam_id=?",id);operLogService.log("恢复归档考试","examId="+id);
    }

    @Transactional
    public void visibility(Long id,Integer resultVisible,Integer answerVisible) {
        Exam exam=lockExam(id);
        if(resultVisible==null || answerVisible==null || (resultVisible!=0 && resultVisible!=1) || (answerVisible!=0 && answerVisible!=1)) throw new BizException("公布配置只能为0或1");
        exam.setResultVisible(resultVisible); exam.setAnswerVisible(answerVisible); examMapper.updateById(exam);
        operLogService.log("修改成绩公布设置",exam.getExamName());
    }

    @Transactional
    public void forceSubmit(Long examId, Long recordId) {
        lockExam(examId); studentExamService.forceSubmit(recordId,examId,"FORCED");
        operLogService.log("强制收卷","examId="+examId+", recordId="+recordId);
    }

    public List<MonitorVO> monitor(Long id) {
        Exam exam=requireExam(id); List<MonitorVO> result=new ArrayList<>();
        Map<Long,ExamRecord> byStudent=recordMapper.selectList(new LambdaQueryWrapper<ExamRecord>().eq(ExamRecord::getExamId,id)).stream().collect(Collectors.toMap(ExamRecord::getStudentId,r->r));
        for(Student s:audience.participants(id)) {
            ExamRecord r=byStudent.get(s.getId());
            MonitorVO vo=new MonitorVO(); vo.setStudentId(s.getId());
            vo.setStudentNo(r==null?s.getStudentNo():r.getStudentNo()); vo.setName(r==null?s.getName():r.getStudentName());
            vo.setPhone(r==null?s.getPhone():r.getStudentPhone()); vo.setClassName(r==null?s.getClassName():r.getStudentClassName());
            vo.setRecordStatus(r==null?"NOT_STARTED":r.getRecordStatus()); vo.setSwitchCount(r==null || r.getSwitchCount()==null?0:r.getSwitchCount());
            if(r!=null) { vo.setRecordId(r.getId()); vo.setLastHeartbeatAt(r.getLastHeartbeatAt()); vo.setDeadline(StudentExamService.deadline(exam,r)); vo.setSubmitType(r.getSubmitType()); vo.setTotalScore("FINISHED".equals(r.getRecordStatus())?r.getTotalScore():null); }
            result.add(vo);
        } return result;
    }

    public List<com.exam.entity.ExamEvent> events(Long examId, Long recordId) {
        requireExam(examId);
        List<Long> ids=recordMapper.selectList(new LambdaQueryWrapper<ExamRecord>().eq(ExamRecord::getExamId,examId)).stream().map(ExamRecord::getId).collect(Collectors.toList());
        if(ids.isEmpty()) return new ArrayList<>();
        LambdaQueryWrapper<com.exam.entity.ExamEvent> w=new LambdaQueryWrapper<com.exam.entity.ExamEvent>().in(com.exam.entity.ExamEvent::getRecordId,ids);
        if(recordId!=null) w.eq(com.exam.entity.ExamEvent::getRecordId,recordId);
        return eventMapper.selectList(w.orderByDesc(com.exam.entity.ExamEvent::getId).last("LIMIT 1000"));
    }

    @Data public static class MonitorVO {
        private Long studentId; private String studentNo; private String name; private String phone; private String className; private Long recordId;
        private String recordStatus; private Integer switchCount; private LocalDateTime lastHeartbeatAt;
        private LocalDateTime deadline; private String submitType; private BigDecimal totalScore;
    }

    private ExamVO toVO(Exam exam) {
        ExamVO vo = new ExamVO();
        vo.setExam(exam);
        vo.setRuntimeStatus(runtimeStatus(exam));
        ExamPaper paper = paperMapper.selectById(exam.getPaperId());
        if (paper != null) {
            vo.setPaperName(paper.getPaperName());
            vo.setTotalScore(paper.getTotalScore());
            vo.setPassScore(paper.getPassScore());
        }
        vo.setStudentCount((long)audience.participants(exam.getId()).size());
        vo.setClassIds(audience.classIds(exam.getId()));
        vo.setClassNames(audience.classNames(exam.getId()));
        vo.setSubmittedCount(recordMapper.selectCount(new LambdaQueryWrapper<ExamRecord>()
                .eq(ExamRecord::getExamId, exam.getId())
                .in(ExamRecord::getRecordStatus, "SUBMITTED", "MARKING", "FINISHED")));
        return vo;
    }

    public static String runtimeStatus(Exam exam) {
        if("ARCHIVED".equals(exam.getStatus())||"DELETED".equals(exam.getStatus()))return exam.getStatus();
        if ("DRAFT".equals(exam.getStatus())) {
            return "DRAFT";
        }
        if ("FINISHED".equals(exam.getStatus())) {
            return "FINISHED";
        }
        LocalDateTime now = LocalDateTime.now();
        if (now.isBefore(exam.getStartTime())) {
            return "PUBLISHED";
        }
        if (now.isAfter(exam.getEndTime())) {
            return "FINISHED";
        }
        return "ONGOING";
    }

    public Map<String, Object> dashboard() {
        Map<String, Object> data = new HashMap<>();
        List<Student> students = studentMapper.selectList(null);
        data.put("studentCount", (long) students.size());

        List<String> classNames = students.stream()
                .map(Student::getClassName)
                .filter(StringUtils::hasText)
                .distinct()
                .sorted()
                .collect(Collectors.toList());
        data.put("classNames", classNames);
        data.put("classCount", (long) classNames.size());

        List<Map<String, Object>> classStats = students.stream()
                .filter(s -> StringUtils.hasText(s.getClassName()))
                .collect(Collectors.groupingBy(Student::getClassName, Collectors.counting()))
                .entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(e -> {
                    Map<String, Object> row = new HashMap<>();
                    row.put("className", e.getKey());
                    row.put("studentCount", e.getValue());
                    return row;
                })
                .collect(Collectors.toList());
        data.put("classStats", classStats);

        LambdaQueryWrapper<Exam> examW = new LambdaQueryWrapper<Exam>().orderByDesc(Exam::getId);
        if (!SecurityUtils.isAdmin()) {
            examW.eq(Exam::getCreatedBy, SecurityUtils.requireUser().getUserId());
        }
        List<Exam> exams = examMapper.selectList(examW);
        data.put("examCount", (long) exams.size());
        data.put("ongoingExamCount", exams.stream().filter(e -> "ONGOING".equals(runtimeStatus(e))).count());

        List<Long> examIds = exams.stream().map(Exam::getId).collect(Collectors.toList());
        long pendingMark = 0;
        long answering = 0;
        long submitted = 0;
        BigDecimal avgScore = BigDecimal.ZERO;
        BigDecimal passRate = BigDecimal.ZERO;
        if (!examIds.isEmpty()) {
            List<ExamRecord> records = recordMapper.selectList(
                    new LambdaQueryWrapper<ExamRecord>().in(ExamRecord::getExamId, examIds));
            pendingMark = records.stream().filter(r -> "MARKING".equals(r.getRecordStatus())).count();
            answering = records.stream().filter(r -> "ANSWERING".equals(r.getRecordStatus())).count();
            submitted = records.stream().filter(r -> !"ANSWERING".equals(r.getRecordStatus())).count();
            List<ExamRecord> finished = records.stream()
                    .filter(r -> "FINISHED".equals(r.getRecordStatus()))
                    .collect(Collectors.toList());
            if (!finished.isEmpty()) {
                BigDecimal sum = finished.stream()
                        .map(r -> r.getTotalScore() == null ? BigDecimal.ZERO : r.getTotalScore())
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
                avgScore = sum.divide(BigDecimal.valueOf(finished.size()), 1, RoundingMode.HALF_UP);
                long passed = finished.stream().filter(r -> Integer.valueOf(1).equals(r.getPassed())).count();
                passRate = BigDecimal.valueOf(passed * 100.0 / finished.size()).setScale(1, RoundingMode.HALF_UP);
            }
        }
        data.put("pendingMarking", pendingMark);
        data.put("answeringCount", answering);
        data.put("submittedCount", submitted);
        data.put("avgScore", avgScore);
        data.put("passRate", passRate);
        data.put("recentExams", exams.stream().limit(5).map(this::toVO).collect(Collectors.toList()));

        List<SysOperLog> logs = logMapper.selectList(
                new LambdaQueryWrapper<SysOperLog>().orderByDesc(SysOperLog::getId).last("LIMIT 8"));
        data.put("recentLogs", logs);
        return data;
    }

    @Data
    public static class ExamVO {
        private Exam exam;
        private String runtimeStatus;
        private String paperName;
        private java.math.BigDecimal totalScore;
        private java.math.BigDecimal passScore;
        private Long studentCount;
        private Long submittedCount;
        private List<Long> studentIds = new ArrayList<>();
        private List<Long> classIds = new ArrayList<>();
        private List<String> classNames = new ArrayList<>();
    }
}
