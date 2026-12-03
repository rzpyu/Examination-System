package com.exam.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.exam.common.BizException;
import com.exam.common.PageResult;
import com.exam.dto.QuestionSaveRequest;
import com.exam.entity.KnowledgePoint;
import com.exam.entity.Question;
import com.exam.entity.QuestionKnowledge;
import com.exam.entity.QuestionOption;
import com.exam.mapper.KnowledgePointMapper;
import com.exam.mapper.QuestionKnowledgeMapper;
import com.exam.mapper.QuestionMapper;
import com.exam.mapper.QuestionOptionMapper;
import com.exam.security.SecurityUtils;
import com.exam.util.QuestionTypes;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
/** 题库：保存时必须至少绑一个知识点；选择题的正确答案从选项 isCorrect 汇总。 */
public class QuestionService {
    private final CatalogService catalog;
    private final QuestionMediaService media;
    private final ResourceLifecycleService lifecycle;
    private final QuestionMapper questionMapper;
    private final QuestionOptionMapper optionMapper;
    private final QuestionKnowledgeMapper questionKnowledgeMapper;
    private final KnowledgePointMapper knowledgePointMapper;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;

    public PageResult<QuestionVO> page(long page,long size,String type,Long categoryId,Long knowledgePointId,String keyword) { return page(page,size,type,categoryId,knowledgePointId,keyword,null); }
    public PageResult<QuestionVO> page(long page, long size, String type, Long categoryId, Long knowledgePointId, String keyword,Integer difficulty) {
        return page(page,size,type,categoryId,knowledgePointId,keyword,difficulty,1);
    }
    public PageResult<QuestionVO> page(long page,long size,String type,Long categoryId,Long knowledgePointId,String keyword,Integer difficulty,Integer status) {
        return page(page,size,type,categoryId,knowledgePointId,keyword,difficulty,status,null);
    }
    public PageResult<QuestionVO> page(long page,long size,String type,Long categoryId,Long knowledgePointId,String keyword,Integer difficulty,Integer status,Long knowledgeScopeId) {
        if(status==null || status< -1 || status>2)throw new BizException("题目状态无效");
        LambdaQueryWrapper<Question> w = new LambdaQueryWrapper<Question>().eq(status!=-1,Question::getStatus, status);
        if(knowledgeScopeId==null)w.eq(Question::getSourceType,"BANK");
        else {
            List<Map<String,Object>> points=jdbc.queryForList("SELECT id,parent_id FROM knowledge_point");
            if(points.stream().noneMatch(r->((Number)r.get("id")).longValue()==knowledgeScopeId))throw new BizException(404,"章节或知识点不存在");
            java.util.Set<Long> ids=KnowledgeDeletionService.subtree(points,java.util.Collections.singletonList(knowledgeScopeId));
            String scope=ids.stream().map(String::valueOf).collect(Collectors.joining(","));
            w.and(q->q.in(Question::getCategoryId,ids).or().in(Question::getPrimaryKnowledgePointId,ids).or().inSql(Question::getId,"SELECT question_id FROM question_knowledge WHERE knowledge_point_id IN ("+scope+")"));
        }
        if (!SecurityUtils.isAdmin()) {
            Long uid = SecurityUtils.requireUser().getUserId();
            w.and(q -> q.eq(Question::getVisibility, "PUBLIC").or().eq(Question::getCreatedBy, uid));
        }
        if (StringUtils.hasText(type)) {
            w.eq(Question::getQuestionType, type);
        }
        if(difficulty!=null) w.eq(Question::getDifficulty,difficulty);
        if (categoryId != null) {
            w.eq(Question::getCategoryId, categoryId);
        }
        if (StringUtils.hasText(keyword)) {
            w.like(Question::getContent, keyword);
        }
        if (knowledgePointId != null) w.eq(Question::getPrimaryKnowledgePointId,knowledgePointId);
        w.orderByDesc(Question::getId);
        Page<Question> p = questionMapper.selectPage(new Page<>(page, size), w);
        List<QuestionVO> records = p.getRecords().stream().map(this::toVO).collect(Collectors.toList());
        return PageResult.of(p.getTotal(), records);
    }

    public QuestionVO detail(Long id) {
        Question question = questionMapper.selectById(id);
        if (question == null || question.getStatus() == 0) {
            throw new BizException("题目不存在");
        }
        requireRead(question);
        return toVO(question);
    }

    /** 按传入 id 顺序返回有效题目，已删除/不存在的跳过；用于 PDF 导出。 */
    public List<QuestionVO> listByIds(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return new ArrayList<>();
        }
        List<Long> distinct = new ArrayList<>(new LinkedHashSet<>(ids));
        distinct.removeIf(Objects::isNull);
        if (distinct.isEmpty()) {
            return new ArrayList<>();
        }
        Map<Long, Question> found = questionMapper.selectList(new LambdaQueryWrapper<Question>()
                        .in(Question::getId, distinct).eq(Question::getStatus, 1))
                .stream().collect(Collectors.toMap(Question::getId, q -> q));
        return distinct.stream().map(found::get).filter(Objects::nonNull).filter(this::canRead).map(this::toVO).collect(Collectors.toList());
    }

    @Transactional
    public Long save(QuestionSaveRequest req) { return saveInternal(req,false); }

    @Transactional
    public Long saveImported(QuestionSaveRequest req) { return saveInternal(req,true); }

    public void validateContent(QuestionSaveRequest req) {
        if(!QuestionTypes.isValid(req.getQuestionType())) throw new BizException("不支持的题型");
        req.setQuestionType(req.getQuestionType().toUpperCase(java.util.Locale.ROOT));
        if((!StringUtils.hasText(req.getContent()) && (req.getContentImageIds()==null || req.getContentImageIds().isEmpty())) || (req.getContent()!=null && req.getContent().length()>30000)) throw new BizException("题干须为1至30000字");
        if(req.getDifficulty()!=null && (req.getDifficulty()<1 || req.getDifficulty()>3)) throw new BizException("难度仅支持1、2、3");
        if(req.getDefaultScore()!=null && (req.getDefaultScore().signum()<=0 || req.getDefaultScore().compareTo(new BigDecimal("9999"))>0 || req.getDefaultScore().scale()>2)) throw new BizException("分值须大于0、不超过9999，最多两位小数");
        if(QuestionTypes.isChoice(req.getQuestionType())) {
            if(req.getOptions()==null || req.getOptions().size()<2 || req.getOptions().size()>8) throw new BizException("选择题须有2至8个选项");
            java.util.Set<String> keys=new java.util.HashSet<>(); int correct=0;
            for(QuestionSaveRequest.OptionItem o:req.getOptions()) {
                if(o==null || !StringUtils.hasText(o.getOptionKey()) || o.getOptionKey().length()>10 || !keys.add(o.getOptionKey()) || (!StringUtils.hasText(o.getOptionContent()) && (o.getImageIds()==null || o.getImageIds().isEmpty()))) throw new BizException("选项编号不得重复，选项内容不能为空");
                if(o.getIsCorrect()!=null && o.getIsCorrect()!=0 && o.getIsCorrect()!=1) throw new BizException("答案标记无效");
                if(Integer.valueOf(1).equals(o.getIsCorrect())) correct++;
            }
            if(correct==0 || (!"MULTIPLE".equals(req.getQuestionType()) && correct!=1) || ("MULTIPLE".equals(req.getQuestionType()) && correct<2)) throw new BizException("单选/判断须有一个正确答案，多选至少两个");
        } else if(!StringUtils.hasText(req.getCorrectAnswer())) throw new BizException("请填写标准或参考答案");
        if(QuestionTypes.COMMAND.equals(req.getQuestionType()))com.exam.util.QuestionExtras.validateRule(req.getCommandRule(),req.getCorrectAnswer());
    }
    private Long saveInternal(QuestionSaveRequest req,boolean imported) {
        validateContent(req);
        if (!QuestionTypes.isValid(req.getQuestionType())) {
            throw new BizException("不支持的题型");
        }
        if (!imported && req.getPrimaryKnowledgePointId()==null && (req.getKnowledgePointIds() == null || req.getKnowledgePointIds().isEmpty())) {
            throw new BizException("请至少绑定一个知识点");
        }
        if (!StringUtils.hasText(req.getContent()) && (req.getContentImageIds()==null || req.getContentImageIds().isEmpty())) {
            throw new BizException("请填写题干");
        }
        LocalDateTime now = LocalDateTime.now();
        if(req.getId()!=null)jdbc.queryForList("SELECT id FROM question WHERE id=? FOR UPDATE",req.getId());
        Question question = req.getId() == null ? new Question() : questionMapper.selectById(req.getId());
        if (question == null) {
            throw new BizException("题目不存在");
        }
        if(req.getId()!=null) { if(!Integer.valueOf(1).equals(question.getStatus()))throw new BizException(409,"题目已停用或移入回收站，请先恢复并启用再修改"); requireWrite(question); }
        if(!imported && req.getId()!=null && "PAPER".equals(question.getSourceType())) throw new BizException("固定导入题目请通过新建导入试卷维护");
        question.setSourceType(imported?"PAPER":"BANK");
        if(imported) { question.setCategoryId(0L); question.setPrimaryKnowledgePointId(null); req.setKnowledgePointIds(java.util.Collections.emptyList()); }
        else {
            Long chosen=req.getPrimaryKnowledgePointId()!=null?req.getPrimaryKnowledgePointId():req.getKnowledgePointIds().get(0);
            KnowledgePoint leaf=catalog.requireLeaf(chosen); question.setPrimaryKnowledgePointId(leaf.getId());
            question.setCategoryId(catalog.chapterOf(leaf.getId())); req.setKnowledgePointIds(java.util.Collections.singletonList(leaf.getId()));
        }
        java.util.Set<String> existing=new java.util.HashSet<>();
        if(req.getId()!=null) {
            existing.addAll(com.exam.util.QuestionExtras.ids(question.getContentImageIds()));
            existing.addAll(com.exam.util.QuestionExtras.ids(question.getAnalysisImageIds()));
            optionMapper.selectList(new LambdaQueryWrapper<QuestionOption>().eq(QuestionOption::getQuestionId,question.getId())).forEach(o->existing.addAll(o.getImageIds()));
        }
        media.validate(req.getContentImageIds(),existing);media.validate(req.getAnalysisImageIds(),existing);
        int imageCount=(req.getContentImageIds()==null?0:req.getContentImageIds().size())+(req.getAnalysisImageIds()==null?0:req.getAnalysisImageIds().size());
        if(QuestionTypes.isChoice(req.getQuestionType()))for(QuestionSaveRequest.OptionItem item:req.getOptions()){media.validate(item.getImageIds(),existing);imageCount+=item.getImageIds()==null?0:item.getImageIds().size();}
        if(imageCount>20)throw new BizException("每题最多关联20张图片");
        question.setContentImageIds(com.exam.util.QuestionExtras.encode(req.getContentImageIds()==null?java.util.Collections.emptyList():req.getContentImageIds()));
        question.setAnalysisImageIds(com.exam.util.QuestionExtras.encode(req.getAnalysisImageIds()==null?java.util.Collections.emptyList():req.getAnalysisImageIds()));
        question.setCommandRule(QuestionTypes.COMMAND.equals(req.getQuestionType())?com.exam.util.QuestionExtras.encode(com.exam.util.QuestionExtras.validateRule(req.getCommandRule(),req.getCorrectAnswer())):"{}");
        question.setQuestionType(req.getQuestionType());
        question.setContent(req.getContent()==null?"":req.getContent());
        question.setAnalysis(req.getAnalysis());
        question.setDifficulty(req.getDifficulty() == null ? 1 : req.getDifficulty());
        question.setDefaultScore(req.getDefaultScore() == null ? BigDecimal.ONE : req.getDefaultScore());
        question.setVisibility(imported?"PRIVATE":StringUtils.hasText(req.getVisibility()) ? req.getVisibility() : "PUBLIC");
        if(!"PUBLIC".equals(question.getVisibility()) && !"PRIVATE".equals(question.getVisibility())) throw new BizException("可见范围无效");
        question.setStatus(1);
        question.setUpdatedAt(now);
        fillCorrectAnswer(question, req);
        if (req.getId() == null) {
            question.setCreatedBy(SecurityUtils.requireUser().getUserId());
            question.setCreatedAt(now);
            questionMapper.insert(question);
        } else {
            questionMapper.updateById(question);
            optionMapper.delete(new LambdaQueryWrapper<QuestionOption>().eq(QuestionOption::getQuestionId, question.getId()));
            questionKnowledgeMapper.delete(new LambdaQueryWrapper<QuestionKnowledge>().eq(QuestionKnowledge::getQuestionId, question.getId()));
        }
        if (QuestionTypes.isChoice(req.getQuestionType()) && req.getOptions() != null) {
            int i = 0;
            for (QuestionSaveRequest.OptionItem item : req.getOptions()) {
                QuestionOption option = new QuestionOption();
                option.setQuestionId(question.getId());
                option.setOptionKey(item.getOptionKey());
                option.setOptionContent(item.getOptionContent()==null?"":item.getOptionContent());
                option.setImageIdsJson(com.exam.util.QuestionExtras.encode(item.getImageIds()==null?java.util.Collections.emptyList():item.getImageIds()));
                option.setIsCorrect(item.getIsCorrect() == null ? 0 : item.getIsCorrect());
                option.setSortNo(item.getSortNo() == null ? i : item.getSortNo());
                optionMapper.insert(option);
                i++;
            }
        }
        for (Long kpId : req.getKnowledgePointIds()) {
            if(knowledgePointMapper.selectById(kpId)==null) throw new BizException("知识点不存在");
            QuestionKnowledge link = new QuestionKnowledge();
            link.setQuestionId(question.getId());
            link.setKnowledgePointId(kpId);
            link.setWeight(BigDecimal.ONE);
            questionKnowledgeMapper.insert(link);
        }
        return question.getId();
    }

    public void delete(Long id) { lifecycle.state("questions",id,"trash"); }

    private boolean canRead(Question q) {
        return SecurityUtils.isAdmin() || "PUBLIC".equals(q.getVisibility()) || Objects.equals(q.getCreatedBy(),SecurityUtils.requireUser().getUserId());
    }
    private void requireRead(Question q) { if(!canRead(q)) throw new BizException(403,"没有权限访问私有题目"); }
    private void requireWrite(Question q) {
        if(!SecurityUtils.isAdmin() && !Objects.equals(q.getCreatedBy(),SecurityUtils.requireUser().getUserId())) throw new BizException(403,"没有权限修改其他教师的题目");
        if(jdbc.queryForObject("SELECT COUNT(*) FROM exam e JOIN exam_paper_question pq ON pq.paper_id=e.paper_id WHERE pq.question_id=? AND e.status <> 'DRAFT'",Long.class,q.getId())>0) throw new BizException(409,"题目被考试引用，原内容保留用于历史查卷；请使用复制创建新版本，停用或移入回收站可阻止后续组卷");
    }

    private void fillCorrectAnswer(Question question, QuestionSaveRequest req) {
        String type = req.getQuestionType();
        if (QuestionTypes.isChoice(type)) {
            if (req.getOptions() == null) {
                throw new BizException("请填写选项");
            }
            String answer = req.getOptions().stream()
                    .filter(o -> o.getIsCorrect() != null && o.getIsCorrect() == 1)
                    .map(QuestionSaveRequest.OptionItem::getOptionKey)
                    .collect(Collectors.joining(","));
            if (!StringUtils.hasText(answer)) {
                throw new BizException("请设置正确答案");
            }
            question.setCorrectAnswer(answer);
        } else {
            question.setCorrectAnswer(req.getCorrectAnswer());
        }
    }

    private QuestionVO toVO(Question question) {
        QuestionVO vo = new QuestionVO();
        vo.setId(question.getId()); vo.setStatus(question.getStatus());
        vo.setCategoryId(question.getCategoryId());
        vo.setSourceType(question.getSourceType()); vo.setPrimaryKnowledgePointId(question.getPrimaryKnowledgePointId());
        KnowledgePoint chapter=knowledgePointMapper.selectById(question.getCategoryId()); vo.setChapterName(chapter==null?null:chapter.getName());
        KnowledgePoint primary=question.getPrimaryKnowledgePointId()==null?null:knowledgePointMapper.selectById(question.getPrimaryKnowledgePointId()); vo.setPrimaryKnowledgePointName(primary==null?null:primary.getName());
        vo.setQuestionType(question.getQuestionType());
        vo.setContent(question.getContent());
        vo.setCorrectAnswer(question.getCorrectAnswer());
        vo.setAnalysis(question.getAnalysis());
        vo.setCommandRule(com.exam.util.QuestionExtras.rule(question.getCommandRule()));
        vo.setContentImageIds(com.exam.util.QuestionExtras.ids(question.getContentImageIds()));
        vo.setAnalysisImageIds(com.exam.util.QuestionExtras.ids(question.getAnalysisImageIds()));
        vo.setDifficulty(question.getDifficulty());
        vo.setDefaultScore(question.getDefaultScore());
        vo.setVisibility(question.getVisibility());
        vo.setCreatedBy(question.getCreatedBy());
        vo.setCreatedAt(question.getCreatedAt());
        vo.setOptions(optionMapper.selectList(new LambdaQueryWrapper<QuestionOption>()
                .eq(QuestionOption::getQuestionId, question.getId())
                .orderByAsc(QuestionOption::getSortNo)));
        List<QuestionKnowledge> links = questionKnowledgeMapper.selectList(
                new LambdaQueryWrapper<QuestionKnowledge>().eq(QuestionKnowledge::getQuestionId, question.getId()));
        vo.setKnowledgePointIds(links.stream().map(QuestionKnowledge::getKnowledgePointId).collect(Collectors.toList()));
        if (!links.isEmpty()) {
            List<KnowledgePoint> kps = knowledgePointMapper.selectBatchIds(vo.getKnowledgePointIds());
            Map<Long, String> names = kps.stream().collect(Collectors.toMap(KnowledgePoint::getId, KnowledgePoint::getName));
            vo.setKnowledgePointNames(vo.getKnowledgePointIds().stream().map(names::get).collect(Collectors.toList()));
        }
        return vo;
    }

    @Data
    public static class QuestionVO {
        private Long id;
        private Integer status;
        private Long categoryId;
        private String sourceType;
        private Long primaryKnowledgePointId;
        private String chapterName;
        private String primaryKnowledgePointName;
        private String questionType;
        private String content;
        private String correctAnswer;
        private com.exam.util.QuestionExtras.CommandRule commandRule;
        private List<String> contentImageIds;
        private List<String> analysisImageIds;
        private String analysis;
        private Integer difficulty;
        private BigDecimal defaultScore;
        private String visibility;
        private Long createdBy;
        private java.time.LocalDateTime createdAt;
        private List<QuestionOption> options;
        private List<Long> knowledgePointIds;
        private List<String> knowledgePointNames;
    }
}
