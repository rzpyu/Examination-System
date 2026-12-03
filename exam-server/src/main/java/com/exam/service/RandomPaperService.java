package com.exam.service;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.exam.common.BizException;
import com.exam.dto.*;
import com.exam.entity.*;
import com.exam.mapper.*;
import com.exam.security.SecurityUtils;
import com.exam.util.QuestionTypes;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.*;
import java.security.SecureRandom;
import java.util.*;
import java.util.stream.Collectors;

/** Capacity-aware hierarchical weighting; supplement only inside selected positive-weight scope and same type. */
@Service @RequiredArgsConstructor
public class RandomPaperService {
    private final QuestionMapper questions;
    private final KnowledgePointMapper points;
    private final CatalogService catalog;
    private final PaperService paperService;
    private final ExamPaperMapper papers;
    private final ObjectMapper json;
    private final OperLogService logs;
    @Data public static class Cell { private Long chapterId;private String chapterName;private Long knowledgePointId;private String knowledgePointName;private String questionType;private int required;private int available; }
    @Data public static class Plan { private int total;private BigDecimal totalScore;private boolean feasible;private List<Cell> cells=new ArrayList<>();private List<String> shortages=new ArrayList<>();private List<String> adjustments=new ArrayList<>(); }
    private static class Prepared { Plan plan=new Plan();List<Question> selected=new ArrayList<>(); }

    /** Hamilton largest remainder: exact total and at most one rounding difference at equal weight. */
    static <K> Map<K,Integer> allocate(int total,Map<K,Integer> weights) {
        long sum=weights.values().stream().mapToLong(Integer::longValue).sum();
        if(total<0 || (total>0 && sum<=0))throw new BizException("配额权重无效");
        Map<K,Integer> result=new LinkedHashMap<>();Map<K,Long> remainder=new LinkedHashMap<>();int used=0;
        for(Map.Entry<K,Integer> e:weights.entrySet()) {
            long product=(long)total*e.getValue();int count=sum==0?0:(int)(product/sum);result.put(e.getKey(),count);remainder.put(e.getKey(),sum==0?0:product%sum);used+=count;
        }
        List<K> order=new ArrayList<>(weights.keySet());order.sort((a,b)->Long.compare(remainder.get(b),remainder.get(a)));
        for(int i=0;i<total-used;i++){K key=order.get(i);result.put(key,result.get(key)+1);}return result;
    }
    public Plan preview(RandomPaperRequest req) { return prepare(req).plan; }
    @Transactional public Long generate(RandomPaperRequest req) {
        Prepared result=prepare(req);
        if(!result.plan.isFeasible())throw new BizException("题库不足，未创建试卷："+String.join("；",result.plan.shortages.subList(0,Math.min(8,result.plan.shortages.size()))));
        Collections.shuffle(result.selected,new SecureRandom());
        Map<String,BigDecimal> scores=req.getTypes().stream().filter(t->t.getCount()>0).collect(Collectors.toMap(t->t.getQuestionType().toUpperCase(Locale.ROOT),RandomPaperRequest.TypeRule::getScore));
        PaperSaveRequest save=new PaperSaveRequest();save.setPaperName(req.getPaperName());save.setPassScore(req.getPassScore());List<PaperSaveRequest.Item> items=new ArrayList<>();
        for(Question q:result.selected){PaperSaveRequest.Item i=new PaperSaveRequest.Item();i.setQuestionId(q.getId());i.setQuestionScore(scores.get(q.getQuestionType()));i.setSortNo(items.size()+1);items.add(i);}save.setQuestions(items);
        Long id=paperService.save(save);ExamPaper paper=papers.selectById(id);paper.setPaperType("RANDOM");paper.setOrigin("BANK_RANDOM");
        try{Map<String,Object> audit=new LinkedHashMap<>();audit.put("algorithm","capacity-aware-hierarchical-v3");audit.put("difficultyPolicy","ANY");audit.put("supplementPolicy","SELECTED_SCOPE_SAME_TYPE");audit.put("request",req);audit.put("distribution",result.plan);audit.put("selectedQuestionIds",result.selected.stream().map(Question::getId).collect(Collectors.toList()));paper.setGenerationRule(json.writeValueAsString(audit));}
        catch(Exception e){throw new BizException("保存组卷规则失败");}
        papers.updateById(paper);logs.log("随机组卷","paperId="+id+", questions="+items.size());return id;
    }
    private Prepared prepare(RandomPaperRequest req) {
        if(req==null||req.getPaperName()==null||req.getPaperName().trim().isEmpty()||req.getPaperName().length()>200)throw new BizException("请填写试卷名称");
        if(req.getTypes()==null||req.getTypes().isEmpty()||req.getTypes().size()>QuestionTypes.ORDER.size())throw new BizException("请配置1至"+QuestionTypes.ORDER.size()+"种题型的数量与分值");
        Map<String,Integer> types=new LinkedHashMap<>();BigDecimal totalScore=BigDecimal.ZERO;int total=0;
        Set<String> seenTypes=new HashSet<>();
        for(RandomPaperRequest.TypeRule t:req.getTypes()) {
            if(t==null||!QuestionTypes.isValid(t.getQuestionType()))throw new BizException("存在不支持的题型");
            String type=t.getQuestionType().toUpperCase(Locale.ROOT);
            if(!seenTypes.add(type))throw new BizException(QuestionTypes.label(type)+"重复配置");
            if(t.getCount()==null||t.getCount()<0||t.getCount()>200)throw new BizException(QuestionTypes.label(type)+"：数量须为0至200道");
            // 数量0表示不参与组卷，未使用题型无需填写分值。
            if(t.getCount()==0)continue;
            if(t.getScore()==null||t.getScore().signum()<=0||t.getScore().compareTo(new BigDecimal("9999"))>0||t.getScore().stripTrailingZeros().scale()>2)throw new BizException(QuestionTypes.label(type)+"：每题分值须大于0且不超过9999，最多两位小数");
            types.put(type,t.getCount());total+=t.getCount();totalScore=totalScore.add(t.getScore().multiply(BigDecimal.valueOf(t.getCount())));
        }
        if(total<1||total>200)throw new BizException("总题量须为1至200道");
        if(totalScore.compareTo(new BigDecimal("999999.99"))>0)throw new BizException("试卷总分不能超过999999.99分");
        if(req.getTotalScore()!=null){
            BigDecimal target=req.getTotalScore();
            if(target.signum()<=0||target.compareTo(new BigDecimal("999999.99"))>0||target.stripTrailingZeros().scale()>2)throw new BizException("试卷总分须大于0且不超过999999.99，最多两位小数");
            if(target.compareTo(totalScore)!=0)throw new BizException("当前题目配分为"+totalScore.stripTrailingZeros().toPlainString()+"分，与试卷总分"+target.stripTrailingZeros().toPlainString()+"分不一致，请调整各题型数量或每题分值");
        }
        if(req.getPassScore()!=null&&(req.getPassScore().signum()<0||req.getPassScore().compareTo(totalScore)>0||req.getPassScore().stripTrailingZeros().scale()>2))throw new BizException("及格分须在0至总分"+totalScore.stripTrailingZeros().toPlainString()+"分之间，最多两位小数");
        if(req.getChapters()==null||req.getChapters().isEmpty()||req.getChapters().size()>30)throw new BizException("请选择1至30个章节");
        Map<Long,Integer> chapterWeights=new LinkedHashMap<>();Map<Long,Map<Long,Integer>> knowledgeWeights=new LinkedHashMap<>();Map<Long,KnowledgePoint> all=points.selectList(new LambdaQueryWrapper<KnowledgePoint>().eq(KnowledgePoint::getStatus,1).orderByAsc(KnowledgePoint::getId)).stream().collect(Collectors.toMap(KnowledgePoint::getId,x->x));
        for(RandomPaperRequest.ChapterRule chapter:req.getChapters()) {
            if(chapter==null||chapter.getChapterId()==null)throw new BizException("章节编号无效");KnowledgePoint root=all.get(chapter.getChapterId());
            if(root==null||root.getParentId()!=0||chapterWeights.containsKey(root.getId()))throw new BizException("章节不存在、不是根章节或重复选择");
            chapterWeights.put(root.getId(),weight(chapter.getWeight()));Map<Long,Integer> children=new LinkedHashMap<>();
            if(chapter.getKnowledgePoints()==null||chapter.getKnowledgePoints().isEmpty()) {
                for(KnowledgePoint n:all.values().stream().sorted(Comparator.comparing(KnowledgePoint::getId)).collect(Collectors.toList()))
                    if(n.getParentId()!=0 && catalog.chapterOf(n.getId()).equals(root.getId()) && all.values().stream().noneMatch(k->n.getId().equals(k.getParentId())))children.put(n.getId(),1);
            } else {
                if(chapter.getKnowledgePoints().size()>200)throw new BizException("知识点数量过多");
                for(RandomPaperRequest.KnowledgeRule rule:chapter.getKnowledgePoints()) {
                    if(rule==null||rule.getKnowledgePointId()==null)throw new BizException("知识点无效");KnowledgePoint n=all.get(rule.getKnowledgePointId());
                    if(n==null||n.getParentId()==0||!catalog.chapterOf(n.getId()).equals(root.getId())||all.values().stream().anyMatch(k->n.getId().equals(k.getParentId()))||children.containsKey(n.getId()))throw new BizException("请选择该章节内不重复的叶子知识点");
                    children.put(n.getId(),weight(rule.getWeight()));
                }
            }
            if(children.isEmpty()||children.values().stream().mapToInt(Integer::intValue).sum()==0)throw new BizException(root.getName()+"下没有参与组卷的知识点");knowledgeWeights.put(root.getId(),children);
        }
        Map<Long,Integer> chapterQuota=allocate(total,chapterWeights);
        Set<Long> leafIds=knowledgeWeights.values().stream().flatMap(m->m.keySet().stream()).collect(Collectors.toSet());
        LambdaQueryWrapper<Question> query=new LambdaQueryWrapper<Question>().eq(Question::getStatus,1).eq(Question::getSourceType,"BANK").in(Question::getPrimaryKnowledgePointId,leafIds);
        if(!SecurityUtils.isAdmin())query.and(w->w.eq(Question::getVisibility,"PUBLIC").or().eq(Question::getCreatedBy,SecurityUtils.requireUser().getUserId()));
        List<Question> pool=questions.selectList(query);Prepared result=new Prepared();result.plan.setTotal(total);result.plan.setTotalScore(totalScore);
        Map<String,Integer> remainingType=new LinkedHashMap<>(types);SecureRandom random=new SecureRandom();
        // Keep the original balanced allocation when every stratum has enough questions.
        // Only shortages are redistributed, retaining each requested type count exactly.
        Map<Long,Map<String,Cell>> cells=new LinkedHashMap<>();
        for(Map.Entry<Long,Integer> cq:chapterQuota.entrySet()) {
            Map<Long,Integer> kpQuota=allocate(cq.getValue(),knowledgeWeights.get(cq.getKey()));
            for(Map.Entry<Long,Integer> kq:kpQuota.entrySet()) {
                Map<String,Integer> typeQuota=allocate(kq.getValue(),remainingType);
                for(Map.Entry<String,Integer> tq:typeQuota.entrySet()) {
                    remainingType.put(tq.getKey(),remainingType.get(tq.getKey())-tq.getValue());
                    if(tq.getValue()==0)continue;
                    List<Question> candidates=pool.stream().filter(q->kq.getKey().equals(q.getPrimaryKnowledgePointId())&&tq.getKey().equals(q.getQuestionType())).collect(Collectors.toList());
                    Cell cell=new Cell();cell.setChapterId(cq.getKey());cell.setChapterName(all.get(cq.getKey()).getName());cell.setKnowledgePointId(kq.getKey());cell.setKnowledgePointName(all.get(kq.getKey()).getName());cell.setQuestionType(tq.getKey());cell.setRequired(tq.getValue());cell.setAvailable(candidates.size());
                    cells.computeIfAbsent(kq.getKey(),k->new LinkedHashMap<>()).put(tq.getKey(),cell);
                }
            }
        }
        for(Map.Entry<String,Integer> type:types.entrySet()) {
            int deficit=0,available=0;
            Map<Long,Integer> chapterSpace=new LinkedHashMap<>();
            Map<Long,Map<Long,Integer>> leafSpace=new LinkedHashMap<>();
            for(Long chapter:chapterWeights.keySet()) {
                if(chapterWeights.get(chapter)==0)continue;
                Map<Long,Integer> space=new LinkedHashMap<>();
                for(Map.Entry<Long,Integer> leaf:knowledgeWeights.get(chapter).entrySet()) {
                    if(leaf.getValue()==0)continue;
                    Cell cell=cells.computeIfAbsent(leaf.getKey(),k->new LinkedHashMap<>()).get(type.getKey());
                    if(cell==null){cell=new Cell();cell.setChapterId(chapter);cell.setChapterName(all.get(chapter).getName());cell.setKnowledgePointId(leaf.getKey());cell.setKnowledgePointName(all.get(leaf.getKey()).getName());cell.setQuestionType(type.getKey());final Long leafId=leaf.getKey();cell.setAvailable((int)pool.stream().filter(q->leafId.equals(q.getPrimaryKnowledgePointId())&&type.getKey().equals(q.getQuestionType())).count());cells.get(leaf.getKey()).put(type.getKey(),cell);}
                    available+=cell.available;
                    if(cell.required>cell.available){deficit+=cell.required-cell.available;result.plan.adjustments.add(cell.chapterName+"/"+cell.knowledgePointName+" "+QuestionTypes.label(cell.questionType)+"原配额"+cell.required+"题，可用"+cell.available+"题，已在所选范围调配");cell.required=cell.available;}
                    space.put(leaf.getKey(),cell.available-cell.required);
                }
                leafSpace.put(chapter,space);chapterSpace.put(chapter,space.values().stream().mapToInt(Integer::intValue).sum());
            }
            if(available<type.getValue())result.plan.shortages.add("所选章节/知识点 "+QuestionTypes.label(type.getKey())+"需"+type.getValue()+"题，现有"+available+"题，缺"+(type.getValue()-available)+"题");
            Map<Long,Integer> supplement=allocateWithinCapacity(deficit,chapterWeights,chapterSpace);
            for(Long chapter:leafSpace.keySet()) {
                Map<Long,Integer> added=allocateWithinCapacity(supplement.getOrDefault(chapter,0),knowledgeWeights.get(chapter),leafSpace.get(chapter));
                for(Map.Entry<Long,Integer> n:added.entrySet())if(n.getValue()>0)cells.get(n.getKey()).get(type.getKey()).required+=n.getValue();
            }
        }
        for(Map<String,Cell> byType:cells.values())for(Cell cell:byType.values()) {
            if(cell.required==0&&cell.available==0)continue;
            result.plan.cells.add(cell);
            List<Question> candidates=pool.stream().filter(q->cell.knowledgePointId.equals(q.getPrimaryKnowledgePointId())&&cell.questionType.equals(q.getQuestionType())).collect(Collectors.toList());
            Collections.shuffle(candidates,random);result.selected.addAll(candidates.subList(0,cell.required));
        }
        result.plan.setFeasible(result.plan.shortages.isEmpty());return result;
    }
    static <K> Map<K,Integer> allocateWithinCapacity(int total,Map<K,Integer> weights,Map<K,Integer> capacity) {
        Map<K,Integer> counts=new LinkedHashMap<>();weights.forEach((k,v)->counts.put(k,0));
        int left=Math.min(total,capacity.entrySet().stream().filter(e->weights.getOrDefault(e.getKey(),0)>0).mapToInt(Map.Entry::getValue).sum());
        while(left>0){Map<K,Integer> active=new LinkedHashMap<>();weights.forEach((k,w)->{if(w>0&&counts.get(k)<capacity.getOrDefault(k,0))active.put(k,w);});Map<K,Integer> round=allocate(left,active);int used=0;for(Map.Entry<K,Integer> e:round.entrySet()){int take=Math.min(e.getValue(),capacity.get(e.getKey())-counts.get(e.getKey()));counts.put(e.getKey(),counts.get(e.getKey())+take);used+=take;}if(used==0)throw new IllegalStateException("No allocation progress");left-=used;}
        return counts;
    }
    private int weight(Integer n){if(n==null||n<0||n>1000)throw new BizException("权重须为0至1000，0表示不参与");return n;}
}
