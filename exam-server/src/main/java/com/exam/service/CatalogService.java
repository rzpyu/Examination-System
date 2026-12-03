package com.exam.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.exam.common.BizException;
import com.exam.entity.KnowledgePoint;
import com.exam.entity.QuestionCategory;
import com.exam.mapper.KnowledgePointMapper;
import com.exam.mapper.QuestionCategoryMapper;
import com.exam.security.SecurityUtils;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
/** 知识点树、题库分类的维护。 */
public class CatalogService {
    private final KnowledgePointMapper knowledgePointMapper;
    private final QuestionCategoryMapper categoryMapper;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    private final KnowledgeDeletionService deletion;

    public List<TreeNode> knowledgeTree() {
        List<KnowledgePoint> all = knowledgePointMapper.selectList(
                new LambdaQueryWrapper<KnowledgePoint>().eq(KnowledgePoint::getStatus, 1)
                        .orderByAsc(KnowledgePoint::getSortNo).orderByAsc(KnowledgePoint::getId));
        List<TreeNode> tree=buildKp(all,0L);
        decorate(tree,availableLeafIds(tree),jdbc.queryForList("SELECT id,parent_id FROM knowledge_point"),jdbc.queryForList("SELECT id,category_id,primary_knowledge_point_id,question_type,status,source_type,visibility,created_by FROM question"),jdbc.queryForList("SELECT question_id,knowledge_point_id FROM question_knowledge"),jdbc.queryForList("SELECT knowledge_point_id FROM student_knowledge_stat"));
        return tree;
    }

    @org.springframework.transaction.annotation.Transactional
    public KnowledgePoint saveKnowledge(KnowledgePoint point) {
        if(point.getId()!=null) {
            KnowledgePoint existing=knowledgePointMapper.selectOne(new LambdaQueryWrapper<KnowledgePoint>().eq(KnowledgePoint::getId,point.getId()).last("FOR UPDATE"));
            if(existing==null||!Integer.valueOf(1).equals(existing.getStatus()))throw new BizException(409,"章节或知识点不存在或已删除，请刷新");
        }
        if(point.getName()==null || point.getName().trim().isEmpty() || point.getName().trim().length()>100) throw new BizException("名称须为1至100字");
        point.setName(point.getName().trim());
        long parent=point.getParentId()==null?0:point.getParentId();
        if(parent!=0) {
            KnowledgePoint p=knowledgePointMapper.selectOne(new LambdaQueryWrapper<KnowledgePoint>().eq(KnowledgePoint::getId,parent).last("FOR UPDATE"));
            if(p==null || !Integer.valueOf(1).equals(p.getStatus()) || (point.getId()!=null && point.getId()==parent)) throw new BizException("上级章节无效");
            java.util.Set<Long> seen=new java.util.HashSet<>(); Long next=parent;
            while(next!=null && next!=0) {
                if(!seen.add(next) || next.equals(point.getId())) throw new BizException("章节不能形成循环");
                KnowledgePoint n=knowledgePointMapper.selectById(next); next=n==null?0:n.getParentId();
            }
        }
        if(point.getId()!=null) {
            KnowledgePoint old=knowledgePointMapper.selectById(point.getId());
            if(!java.util.Objects.equals(old.getParentId(),parent) && (jdbc.queryForObject("SELECT COUNT(*) FROM knowledge_point WHERE parent_id=?",Long.class,point.getId())>0 || jdbc.queryForObject("SELECT COUNT(*) FROM question WHERE primary_knowledge_point_id=? OR category_id=?",Long.class,point.getId(),point.getId())>0)) throw new BizException("已有关联题目或下级，不能移动所属章节");
        }
        if(knowledgePointMapper.selectCount(new LambdaQueryWrapper<KnowledgePoint>().eq(KnowledgePoint::getParentId,parent).eq(KnowledgePoint::getName,point.getName()).eq(KnowledgePoint::getStatus,1).ne(point.getId()!=null,KnowledgePoint::getId,point.getId()))>0) throw new BizException("同级名称已存在");
        LocalDateTime now = LocalDateTime.now();
        if (point.getParentId() == null) {
            point.setParentId(0L);
        }
        if (!StringUtils.hasText(point.getName())) {
            throw new BizException(point.getParentId() == 0L ? "请填写分类名称" : "请填写知识点名称");
        }
        if (point.getStatus() == null) {
            point.setStatus(1);
        }
        point.setUpdatedAt(now);
        if (point.getId() == null) {
            point.setCreatedBy(SecurityUtils.requireUser().getUserId());
            point.setCreatedAt(now);
            knowledgePointMapper.insert(point);
        } else {
            knowledgePointMapper.updateById(point);
        }
        return point;
    }

    public void deleteKnowledge(Long id) {
        deletion.delete(id);
    }

    /** 题库「分类」= 知识点树根节点（parentId=0）。在知识点页新增分类后，出题下拉即可看到。 */
    public List<QuestionCategory> listCategories() {
        List<KnowledgePoint> roots = knowledgePointMapper.selectList(
                new LambdaQueryWrapper<KnowledgePoint>()
                        .eq(KnowledgePoint::getParentId, 0L)
                        .eq(KnowledgePoint::getStatus, 1)
                        .orderByAsc(KnowledgePoint::getSortNo)
                        .orderByAsc(KnowledgePoint::getId));
        List<QuestionCategory> list = new ArrayList<>();
        for (KnowledgePoint p : roots) {
            QuestionCategory c = new QuestionCategory();
            c.setId(p.getId());
            c.setCategoryName(p.getName());
            c.setParentId(0L);
            c.setSortNo(p.getSortNo());
            list.add(c);
        }
        return list;
    }

    public QuestionCategory saveCategory(QuestionCategory category) {
        if (category.getParentId() == null) {
            category.setParentId(0L);
        }
        if (category.getId() == null) {
            category.setCreatedAt(LocalDateTime.now());
            categoryMapper.insert(category);
        } else {
            categoryMapper.updateById(category);
        }
        return category;
    }

    public void deleteCategory(Long id) {
        categoryMapper.deleteById(id);
    }

    public KnowledgePoint requireLeaf(Long id) {
        KnowledgePoint kp=id==null?null:knowledgePointMapper.selectOne(new LambdaQueryWrapper<KnowledgePoint>().eq(KnowledgePoint::getId,id).last("FOR UPDATE"));
        if(kp==null || !Integer.valueOf(1).equals(kp.getStatus())) throw new BizException("知识点不存在或已停用");
        // Legacy clients selected a chapter directly; retain compatibility with an explicit generic subsection.
        if(kp.getParentId()==null || kp.getParentId()==0) {
            knowledgePointMapper.selectOne(new LambdaQueryWrapper<KnowledgePoint>().eq(KnowledgePoint::getId,id).last("FOR UPDATE"));
            String name="综合（待细分）";
            KnowledgePoint leaf=knowledgePointMapper.selectOne(new LambdaQueryWrapper<KnowledgePoint>().eq(KnowledgePoint::getParentId,id).eq(KnowledgePoint::getName,name).eq(KnowledgePoint::getStatus,1).last("LIMIT 1"));
            if(leaf==null) { leaf=new KnowledgePoint(); leaf.setParentId(id); leaf.setName(name); leaf.setStatus(1); leaf.setSortNo(999); leaf.setCreatedBy(SecurityUtils.requireUser().getUserId()); leaf.setCreatedAt(LocalDateTime.now()); leaf.setUpdatedAt(LocalDateTime.now()); knowledgePointMapper.insert(leaf); }
            return leaf;
        }
        if(knowledgePointMapper.selectCount(new LambdaQueryWrapper<KnowledgePoint>().eq(KnowledgePoint::getParentId,id).eq(KnowledgePoint::getStatus,1))>0) throw new BizException("请选择具体叶子知识点");
        return kp;
    }
    public Long chapterOf(Long id) {
        java.util.Set<Long> seen=new java.util.HashSet<>(); KnowledgePoint n=knowledgePointMapper.selectById(id);
        while(n!=null && n.getParentId()!=null && n.getParentId()!=0) {
            if(!seen.add(n.getId())) throw new BizException("知识点层级循环");
            n=knowledgePointMapper.selectById(n.getParentId());
        }
        if(n==null || !Integer.valueOf(1).equals(n.getStatus())) throw new BizException("所属章节无效");
        return n.getId();
    }

    private List<TreeNode> buildKp(List<KnowledgePoint> all, Long parentId) {
        Map<Long, List<KnowledgePoint>> grouped = all.stream()
                .collect(Collectors.groupingBy(p -> p.getParentId() == null ? 0L : p.getParentId()));
        return toNodes(grouped, parentId);
    }

    private List<TreeNode> toNodes(Map<Long, List<KnowledgePoint>> grouped, Long parentId) {
        List<KnowledgePoint> children = grouped.getOrDefault(parentId, new ArrayList<>());
        List<TreeNode> nodes = new ArrayList<>();
        for (KnowledgePoint p : children) {
            TreeNode node = new TreeNode();
            node.setId(p.getId());
            node.setName(p.getName());
            node.setParentId(p.getParentId());
            node.setCode(p.getCode());
            node.setSortNo(p.getSortNo());
            node.setChildren(toNodes(grouped, p.getId()));
            node.setNodeType(p.getParentId()==null || p.getParentId()==0 ? "CHAPTER" : node.getChildren().isEmpty()?"KNOWLEDGE":"GROUP");
            nodes.add(node);
        }
        return nodes;
    }

    /** 仅统计当前树中可选的活跃叶子，避免已删除下级或非叶子题目虚增可抽题数。 */
    private java.util.Set<Long> availableLeafIds(List<TreeNode> nodes){
        java.util.Set<Long> ids=new java.util.HashSet<>();
        for(TreeNode node:nodes){if("KNOWLEDGE".equals(node.getNodeType()))ids.add(node.getId());ids.addAll(availableLeafIds(node.getChildren()));}
        return ids;
    }

    private static long number(Object value){return value==null?0:((Number)value).longValue();}
    private void decorate(List<TreeNode> nodes,java.util.Set<Long> availableLeaves,List<Map<String,Object>> points,List<Map<String,Object>> questions,List<Map<String,Object>> links,List<Map<String,Object>> stats){
        for(TreeNode node:nodes){
            java.util.Set<Long> scope=KnowledgeDeletionService.subtree(points,java.util.Collections.singletonList(node.getId()));
            java.util.Set<Long> linked=new java.util.HashSet<>();for(Map<String,Object> link:links)if(scope.contains(number(link.get("knowledge_point_id"))))linked.add(number(link.get("question_id")));
            for(Map<String,Object> q:questions){
                boolean primary=scope.contains(number(q.get("primary_knowledge_point_id"))),related=primary||scope.contains(number(q.get("category_id")))||linked.contains(number(q.get("id")));
                if(!related)continue;
                node.relatedQuestionCount++;
                long status=number(q.get("status"));
                boolean available=status==1&&"BANK".equals(q.get("source_type"))&&primary&&availableLeaves.contains(number(q.get("primary_knowledge_point_id")))&&(SecurityUtils.isAdmin()||"PUBLIC".equals(q.get("visibility"))||number(q.get("created_by"))==SecurityUtils.requireUser().getUserId());
                if(available){node.questionCount++;node.questionTypeCounts.merge(String.valueOf(q.get("question_type")),1L,Long::sum);}
                else if(status==2)node.disabledQuestionCount++;
                else if(status==0)node.trashedQuestionCount++;
                else if(status==1&&"PAPER".equals(q.get("source_type")))node.fixedQuestionCount++;
                else node.otherQuestionCount++;
            }
            node.statisticsCount=stats.stream().filter(r->scope.contains(number(r.get("knowledge_point_id")))).count();
            decorate(node.getChildren(),availableLeaves,points,questions,links,stats);
        }
    }

    @Data
    public static class TreeNode {
        private Long id;
        private String name;
        private Long parentId;
        private String code;
        private Integer sortNo;
        private String nodeType;
        private long questionCount;
        private Map<String,Long> questionTypeCounts=new java.util.LinkedHashMap<>();
        private long relatedQuestionCount;
        private long disabledQuestionCount;
        private long trashedQuestionCount;
        private long fixedQuestionCount;
        private long otherQuestionCount;
        private long statisticsCount;
        private List<TreeNode> children;
    }
}
