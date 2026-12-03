package com.exam.service;

import com.exam.common.BizException;
import com.exam.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

/** Empty subtrees can be removed together; stale derived rows are not genuine dependencies. */
@Service @RequiredArgsConstructor
public class KnowledgeDeletionService {
    private final JdbcTemplate jdbc;
    private final OperLogService operLogService;
    private static long n(Object v){return v==null?0:((Number)v).longValue();}
    private static long id(Map<String,Object> r){return n(r.get("id"));}
    static Set<Long> subtree(List<Map<String,Object>> points,Collection<Long> roots){
        Set<Long> ids=new TreeSet<>(roots);boolean expanded;
        do{expanded=false;for(Map<String,Object> row:points)if(ids.contains(n(row.get("parent_id"))))expanded|=ids.add(id(row));}while(expanded);
        return ids;
    }
    private static class Inspection {
        Set<Long> ids;
        Map<String,Object> result=new LinkedHashMap<>();
        List<Map<String,Object>> staleLinks,staleStats;
    }
    private Inspection inspect(Long root,boolean lock){
        List<Map<String,Object>> points=jdbc.queryForList("SELECT * FROM knowledge_point ORDER BY id LIMIT 5001"+(lock?" FOR UPDATE":""));
        if(points.size()>5000)throw new BizException(409,"知识点数量超过在线删除上限，请在维护窗口处理");
        Map<String,Object> node=points.stream().filter(r->id(r)==root&&n(r.get("status"))==1).findFirst().orElseThrow(()->new BizException(404,"章节或知识点不存在或已删除"));
        Inspection p=new Inspection();p.ids=subtree(points,Collections.singletonList(root));
        NamedParameterJdbcTemplate db=new NamedParameterJdbcTemplate(jdbc);MapSqlParameterSource args=new MapSqlParameterSource("ids",p.ids);
        List<Map<String,Object>> questions=db.queryForList("SELECT q.id,q.status,q.source_type FROM question q WHERE q.primary_knowledge_point_id IN (:ids) OR q.category_id IN (:ids) OR EXISTS(SELECT 1 FROM question_knowledge k WHERE k.question_id=q.id AND k.knowledge_point_id IN (:ids)) ORDER BY q.id"+(lock?" FOR UPDATE":""),args);
        // A missing question can still be referenced by an historical answer; keep such links.
        List<Map<String,Object>> history=db.queryForList("SELECT DISTINCT a.id FROM exam_answer a JOIN exam_record r ON r.id=a.record_id JOIN question_knowledge k ON k.question_id=a.question_id WHERE k.knowledge_point_id IN (:ids)",args);
        p.staleLinks=db.queryForList("SELECT k.id FROM question_knowledge k WHERE k.knowledge_point_id IN (:ids) AND NOT EXISTS(SELECT 1 FROM question q WHERE q.id=k.question_id) AND NOT EXISTS(SELECT 1 FROM exam_answer a JOIN exam_record r ON r.id=a.record_id WHERE a.question_id=k.question_id)"+(lock?" FOR UPDATE":""),args);
        List<Map<String,Object>> statRows=db.queryForList("SELECT s.id,s.student_id,s.knowledge_point_id FROM student_knowledge_stat s WHERE s.knowledge_point_id IN (:ids)"+(lock?" FOR UPDATE":""),args);
        List<Map<String,Object>> supported=db.queryForList("SELECT DISTINCT r.student_id,k.knowledge_point_id FROM exam_record r JOIN student st ON st.id=r.student_id JOIN exam_answer a ON a.record_id=r.id JOIN question_knowledge k ON k.question_id=a.question_id WHERE r.record_status='FINISHED' AND k.knowledge_point_id IN (:ids)",args);
        // Older imports may have lost question links. Nonzero history backed by an existing finished
        // exam must not be silently treated as disposable derived data.
        Set<Long> historicalStats=new HashSet<>();
        for(Map<String,Object> r:db.queryForList("SELECT DISTINCT s.id FROM student_knowledge_stat s JOIN exam_record r ON r.student_id=s.student_id AND r.exam_id=s.last_exam_id WHERE s.knowledge_point_id IN (:ids) AND r.record_status='FINISHED' AND (s.exam_count>0 OR s.question_count>0 OR s.full_score>0 OR s.got_score>0)",args))historicalStats.add(id(r));
        Set<String> supportedKeys=new HashSet<>();for(Map<String,Object> r:supported)supportedKeys.add(n(r.get("student_id"))+":"+n(r.get("knowledge_point_id")));
        p.staleStats=new ArrayList<>();for(Map<String,Object> r:statRows)if(!supportedKeys.contains(n(r.get("student_id"))+":"+n(r.get("knowledge_point_id")))&&!historicalStats.contains(id(r)))p.staleStats.add(r);
        long validStats=statRows.size()-p.staleStats.size();boolean manageable=SecurityUtils.isAdmin()||points.stream().filter(r->p.ids.contains(id(r))&&n(r.get("status"))==1).allMatch(r->n(r.get("created_by"))==SecurityUtils.requireUser().getUserId());
        List<String> blockers=new ArrayList<>();
        if(!manageable)blockers.add("仅管理员或全部下级节点的创建者可以删除该分支");
        if(!questions.isEmpty())blockers.add("仍关联 "+questions.size()+" 道实际题目（包含停用、回收站及固定卷题目）");
        if(!history.isEmpty())blockers.add("仍关联 "+history.size()+" 条历史作答，请通过备份清理处理历史数据");
        if(validStats>0)blockers.add("仍有 "+validStats+" 条有效学情统计");
        Map<String,Object> result=p.result;result.put("id",root);result.put("name",node.get("name"));result.put("nodeCount",points.stream().filter(r->p.ids.contains(id(r))&&n(r.get("status"))==1).count());
        result.put("enabledQuestions",questions.stream().filter(r->n(r.get("status"))==1).count());result.put("disabledQuestions",questions.stream().filter(r->n(r.get("status"))==2).count());result.put("trashedQuestions",questions.stream().filter(r->n(r.get("status"))==0).count());result.put("fixedQuestions",questions.stream().filter(r->"PAPER".equals(r.get("source_type"))).count());
        result.put("actualQuestions",questions.size());result.put("historicalAnswers",history.size());result.put("validStatistics",validStats);result.put("staleLinks",p.staleLinks.size());result.put("staleStatistics",p.staleStats.size());result.put("blockers",blockers);result.put("canDelete",blockers.isEmpty());result.put("manageable",manageable);
        return p;
    }
    public Map<String,Object> preview(Long id){return inspect(id,false).result;}
    @Transactional(isolation=Isolation.SERIALIZABLE,timeout=30)
    public void delete(Long id){
        Inspection p=inspect(id,true);
        if(!Boolean.TRUE.equals(p.result.get("canDelete")))throw new BizException(409,String.join("；",(List<String>)p.result.get("blockers"))+"。请查看删除预检或由管理员备份清理关联数据");
        for(Map<String,Object> row:p.staleLinks)jdbc.update("DELETE FROM question_knowledge WHERE id=?",row.get("id"));
        for(Map<String,Object> row:p.staleStats)jdbc.update("DELETE FROM student_knowledge_stat WHERE id=?",row.get("id"));
        NamedParameterJdbcTemplate db=new NamedParameterJdbcTemplate(jdbc);db.update("UPDATE knowledge_point SET status=0,updated_at=CURRENT_TIMESTAMP WHERE id IN (:ids)",new MapSqlParameterSource("ids",p.ids));
        operLogService.logAs(SecurityUtils.requireUser().getUserId(),SecurityUtils.requireUser().getUsername(),"删除空章节/知识点分支","root="+id+"; nodes="+p.ids+"; staleLinks="+p.staleLinks.size()+"; staleStats="+p.staleStats.size());
    }
}
