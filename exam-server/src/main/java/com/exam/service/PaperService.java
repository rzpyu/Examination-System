package com.exam.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.exam.common.BizException;
import com.exam.common.PageResult;
import com.exam.dto.PaperSaveRequest;
import com.exam.entity.ExamPaper;
import com.exam.entity.ExamPaperQuestion;
import com.exam.entity.Question;
import com.exam.entity.QuestionKnowledge;
import com.exam.mapper.ExamPaperMapper;
import com.exam.mapper.ExamPaperQuestionMapper;
import com.exam.mapper.QuestionKnowledgeMapper;
import com.exam.mapper.QuestionMapper;
import com.exam.security.SecurityUtils;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
/** 组卷。未绑定知识点的题目不能加入试卷。 */
public class PaperService {
    private final ExamPaperMapper paperMapper;
    private final ResourceLifecycleService lifecycle;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    private final QuestionService questions;

    @Transactional public Long editCopiedQuestion(Long paperId,Long questionId,com.exam.dto.QuestionSaveRequest req) {
        jdbc.queryForList("SELECT id FROM exam_paper WHERE id=? FOR UPDATE",paperId);
        ExamPaper paper=paperMapper.selectById(paperId);
        if(paper==null)throw new BizException(404,"试卷不存在");
        requireOwner(paper);ensureEditable(paperId);
        if(!java.util.Arrays.asList("COPY","BANK_MANUAL").contains(paper.getOrigin())||!Integer.valueOf(1).equals(paper.getStatus())||jdbc.queryForObject("SELECT COUNT(*) FROM exam_paper_question WHERE paper_id=? AND question_id=?",Long.class,paperId,questionId)==0)throw new BizException(403,"仅启用的手动试卷或独立副本中的题目可在此维护");
        Question q=questionMapper.selectById(questionId);if(q==null)throw new BizException(404,"题目不存在");
        if("BANK_MANUAL".equals(paper.getOrigin())&&!"PAPER".equals(q.getSourceType()))throw new BizException(403,"题库引用题请在题库维护，避免改变其他试卷");
        req.setId(questionId);
        return "PAPER".equals(q.getSourceType())?questions.saveImported(req):questions.save(req);
    }
    private final ExamPaperQuestionMapper paperQuestionMapper;
    private final QuestionMapper questionMapper;
    private final QuestionKnowledgeMapper questionKnowledgeMapper;
    private final com.exam.mapper.ExamMapper examMapper;

    public PageResult<ExamPaper> page(long page, long size, String keyword) {
        return page(page,size,keyword,1);
    }
    public PageResult<ExamPaper> page(long page,long size,String keyword,Integer status) {
        if(status==null||status<0||status>2)throw new BizException("试卷状态无效");
        LambdaQueryWrapper<ExamPaper> w = new LambdaQueryWrapper<ExamPaper>().eq(ExamPaper::getStatus, status);
        if (StringUtils.hasText(keyword)) {
            w.like(ExamPaper::getPaperName, keyword);
        }
        if (!SecurityUtils.isAdmin()) {
            w.eq(ExamPaper::getCreatedBy, SecurityUtils.requireUser().getUserId());
        }
        w.orderByDesc(ExamPaper::getId);
        Page<ExamPaper> p = paperMapper.selectPage(new Page<>(page, size), w);
        return PageResult.of(p.getTotal(), p.getRecords());
    }

    public PaperVO detail(Long id) {
        ExamPaper paper = paperMapper.selectById(id);
        if (paper == null) {
            throw new BizException("试卷不存在");
        }
        requireOwner(paper);
        PaperVO vo = new PaperVO();
        vo.setPaper(paper);
        List<ExamPaperQuestion> items = paperQuestionMapper.selectList(
                new LambdaQueryWrapper<ExamPaperQuestion>().eq(ExamPaperQuestion::getPaperId, id)
                        .orderByAsc(ExamPaperQuestion::getSortNo));
        List<PaperQuestionVO> questions = new ArrayList<>();
        for (ExamPaperQuestion item : items) {
            jdbc.queryForList("SELECT id FROM question WHERE id=? FOR UPDATE",item.getQuestionId());
            Question q = questionMapper.selectById(item.getQuestionId());
            PaperQuestionVO qv = new PaperQuestionVO();
            qv.setQuestionId(item.getQuestionId());
            qv.setQuestionScore(item.getQuestionScore());
            qv.setSortNo(item.getSortNo());
            if (q != null) {
                qv.setContent(q.getContent());
                qv.setQuestionType(q.getQuestionType());
                qv.setSourceType(q.getSourceType());
            }
            questions.add(qv);
        }
        vo.setQuestions(questions);
        return vo;
    }

    @Transactional
    public Long save(PaperSaveRequest req) {
        if (req.getQuestions() == null || req.getQuestions().isEmpty() || req.getQuestions().size()>200) {
            throw new BizException("试卷须包含1至200道题");
        }
        if(!StringUtils.hasText(req.getPaperName()) || req.getPaperName().length()>200) throw new BizException("请填写200字以内试卷名称");
        if(req.getId()!=null) {
            jdbc.queryForList("SELECT id FROM exam_paper WHERE id=? FOR UPDATE",req.getId());
            ensureEditable(req.getId());
            ExamPaper existing=paperMapper.selectById(req.getId());
            if(existing==null)throw new BizException(404,"试卷不存在");
            requireOwner(existing);
            if(existing!=null && !Integer.valueOf(1).equals(existing.getStatus()))throw new BizException(409,"试卷已停用或移入回收站，请先恢复并启用");
            if(existing!=null && !java.util.Arrays.asList("BANK_MANUAL","COPY").contains(existing.getOrigin())) throw new BizException("导入卷或随机卷保留原始来源，请新建试卷调整题目");
        }
        java.util.Set<Long> used=new java.util.HashSet<>();
        for (PaperSaveRequest.Item item : req.getQuestions()) {
            if(item==null||item.getQuestionScore()==null || item.getQuestionScore().signum()<=0 || item.getQuestionScore().compareTo(new BigDecimal("9999"))>0||item.getQuestionScore().stripTrailingZeros().scale()>2) throw new BizException("题目分值必须大于0且不超过9999，最多两位小数");
            boolean inline=item.getQuestion()!=null;
            if(inline){
                if(item.getQuestionId()!=null||item.getQuestion().getId()!=null)throw new BizException("手动新题不能指定已有题目编号");
                item.getQuestion().setDefaultScore(item.getQuestionScore());
                item.setQuestionId(questions.saveImported(item.getQuestion()));
            }
            if(item.getQuestionId()==null||!used.add(item.getQuestionId()))throw new BizException("请选择不重复的题目");
            Long kpCount = questionKnowledgeMapper.selectCount(new LambdaQueryWrapper<QuestionKnowledge>()
                    .eq(QuestionKnowledge::getQuestionId, item.getQuestionId()));
            boolean copiedImport=req.getId()!=null&&jdbc.queryForObject("SELECT COUNT(*) FROM exam_paper p JOIN exam_paper_question pq ON pq.paper_id=p.id WHERE p.id=? AND p.origin IN ('COPY','BANK_MANUAL') AND pq.question_id=?",Long.class,req.getId(),item.getQuestionId())>0;
            if (kpCount == 0 && !copiedImport && !inline) {
                throw new BizException("存在未绑定知识点的题目，不能组卷");
            }
            jdbc.queryForList("SELECT id FROM question WHERE id=? FOR UPDATE",item.getQuestionId());
            Question q = questionMapper.selectById(item.getQuestionId());
            if (q == null || !Integer.valueOf(1).equals(q.getStatus())) {
                throw new BizException("题目不存在或已删除");
            }
            if("PAPER".equals(q.getSourceType())&&!copiedImport&&!inline)throw new BizException(403,"试卷专用题不能通过编号跨试卷引用");
            if(!SecurityUtils.isAdmin() && !"PUBLIC".equals(q.getVisibility()) && !java.util.Objects.equals(q.getCreatedBy(),SecurityUtils.requireUser().getUserId())) throw new BizException(403,"无权使用其他教师的私有题目");
        }
        BigDecimal total = req.getQuestions().stream()
                .map(i -> i.getQuestionScore() == null ? BigDecimal.ZERO : i.getQuestionScore())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if(total.compareTo(new BigDecimal("999999.99"))>0)throw new BizException("总分不能超过999999.99");
        if(req.getPassScore()!=null && (req.getPassScore().signum()<0 || req.getPassScore().compareTo(total)>0||req.getPassScore().stripTrailingZeros().scale()>2)) throw new BizException("及格分必须在0至总分之间，最多两位小数");
        LocalDateTime now = LocalDateTime.now();
        ExamPaper paper = req.getId() == null ? new ExamPaper() : paperMapper.selectById(req.getId());
        if (paper == null) {
            throw new BizException("试卷不存在");
        }
        if(req.getId()!=null) requireOwner(paper);
        paper.setPaperName(req.getPaperName());
        if(req.getId()==null) { paper.setPaperType("FIXED");paper.setOrigin("BANK_MANUAL"); }
        paper.setTotalScore(total);
        paper.setPassScore(req.getPassScore() == null ? total.multiply(new BigDecimal("0.6")) : req.getPassScore());
        paper.setQuestionCount(req.getQuestions().size());
        paper.setStatus(1);
        paper.setUpdatedAt(now);
        if (req.getId() == null) {
            paper.setCreatedBy(SecurityUtils.requireUser().getUserId());
            paper.setCreatedAt(now);
            paperMapper.insert(paper);
        } else {
            paperMapper.updateById(paper);
            paperQuestionMapper.delete(new LambdaQueryWrapper<ExamPaperQuestion>().eq(ExamPaperQuestion::getPaperId, paper.getId()));
        }
        int sort = 1;
        for (PaperSaveRequest.Item item : req.getQuestions()) {
            ExamPaperQuestion row = new ExamPaperQuestion();
            row.setPaperId(paper.getId());
            row.setQuestionId(item.getQuestionId());
            row.setQuestionScore(item.getQuestionScore());
            row.setSortNo(item.getSortNo() == null ? sort : item.getSortNo());
            paperQuestionMapper.insert(row);
            sort++;
        }
        return paper.getId();
    }

    public void delete(Long id) { lifecycle.state("papers",id,"trash"); }

    private void requireOwner(ExamPaper paper) {
        if(!SecurityUtils.isAdmin() && !java.util.Objects.equals(paper.getCreatedBy(),SecurityUtils.requireUser().getUserId())) throw new BizException(403,"没有权限操作其他教师的试卷");
    }

    private void ensureEditable(Long id) {
        if(examMapper.selectCount(new LambdaQueryWrapper<com.exam.entity.Exam>().eq(com.exam.entity.Exam::getPaperId,id).ne(com.exam.entity.Exam::getStatus,"DRAFT"))>0) throw new BizException(409,"试卷被考试引用，原内容保留用于查卷；请复制为独立新版本，停用或移入回收站可阻止新建考试使用");
    }

    public List<ExamPaper> options() {
        LambdaQueryWrapper<ExamPaper> w = new LambdaQueryWrapper<ExamPaper>().eq(ExamPaper::getStatus,1);
        if(!SecurityUtils.isAdmin())w.eq(ExamPaper::getCreatedBy,SecurityUtils.requireUser().getUserId());
        return paperMapper.selectList(w.orderByDesc(ExamPaper::getId));
    }

    @Data
    public static class PaperVO {
        private ExamPaper paper;
        private List<PaperQuestionVO> questions;
    }

    @Data
    public static class PaperQuestionVO {
        private Long questionId;
        private String content;
        private String questionType;
        private String sourceType;
        private BigDecimal questionScore;
        private Integer sortNo;
    }
}
