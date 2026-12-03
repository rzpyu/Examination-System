package com.exam.service;

import com.exam.common.BizException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.util.*;
import java.util.stream.Collectors;

/** Server-written copy provenance lives in the existing, non-editable generation_rule JSON. */
@Service @RequiredArgsConstructor
public class PaperCopyCleanupService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private static final String KEY="copyCleanup",FORMAT="xxhf-paper-copy-v1";
    private static final int MAX=5000;
    private static long number(Object value){return value==null?0:((Number)value).longValue();}
    private static String marks(Collection<?> ids){return String.join(",",Collections.nCopies(ids.size(),"?"));}

    public void record(long paperId,long sourcePaperId,List<Long> questionIds,Object originalRule) {
        if(questionIds.size()>MAX)throw new BizException(400,"一次最多复制5000道题目");
        Map<String,Object> rule=new LinkedHashMap<>();
        try {
            if(originalRule!=null) {
                JsonNode node=json.readTree(String.valueOf(originalRule));
                if(node!=null&&node.isObject())rule=json.convertValue(node,new com.fasterxml.jackson.core.type.TypeReference<LinkedHashMap<String,Object>>(){});
                else rule.put("sourceGenerationRule",originalRule);
            }
        } catch(Exception e){rule.put("sourceGenerationRule",originalRule);}
        Map<String,Object> marker=new LinkedHashMap<>();marker.put("format",FORMAT);marker.put("paperId",paperId);marker.put("sourcePaperId",sourcePaperId);marker.put("questionIds",questionIds);
        rule.put(KEY,marker);
        try {jdbc.update("UPDATE exam_paper SET generation_rule=? WHERE id=?",json.writeValueAsString(rule),paperId);}
        catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalStateException(e);}
    }

    public static class Plan {
        final List<Map<String,Object>> links=new ArrayList<>(),deleted=new ArrayList<>(),retained=new ArrayList<>();
        final Map<String,List<Map<String,Object>>> tables=new LinkedHashMap<>();
        boolean tracked;
        public Map<String,Object> summary(){
            Map<String,Object> out=new LinkedHashMap<>();out.put("trackingAvailable",tracked);out.put("deleteCopiedQuestionCount",deleted.size());out.put("retainedQuestionCount",retained.size());
            out.put("retainedQuestions",retained.stream().limit(20).collect(Collectors.toList()));
            out.put("policy","只同步清理本试卷明确记录、仍为私有、归属一致且无其他试卷或答卷引用的题目副本。普通题库、共享、公开、归属变化及无来源标记的旧题目保留；旧副本不猜测归属。");return out;
        }
    }

    public Plan plan(Map<String,Object> paper,boolean lock) {
        long pid=number(paper.get("id"));Plan result=new Plan();Set<Long> owned=new TreeSet<>();
        if("COPY".equals(paper.get("origin")))try {
            JsonNode marker=json.readTree(String.valueOf(paper.get("generation_rule"))).path(KEY),ids=marker.path("questionIds");
            if(FORMAT.equals(marker.path("format").asText())&&marker.path("paperId").isIntegralNumber()&&marker.path("paperId").asLong()==pid&&ids.isArray()&&ids.size()<=MAX){
                for(JsonNode id:ids){if(!id.isIntegralNumber()||!id.canConvertToLong()||id.asLong()<=0)throw new IllegalArgumentException();owned.add(id.asLong());}
                result.tracked=true;
            }
        } catch(Exception ignored){owned.clear();result.tracked=false;}
        String suffix=lock?" FOR UPDATE":"";
        result.links.addAll(jdbc.queryForList("SELECT * FROM exam_paper_question WHERE paper_id=? ORDER BY id"+suffix,pid));
        result.tables.put("exam_paper",Collections.singletonList(paper));result.tables.put("exam_paper_question",result.links);result.tables.put("question",result.deleted);
        Set<Long> candidates=new TreeSet<>(owned);for(Map<String,Object> link:result.links)candidates.add(number(link.get("question_id")));
        if(candidates.isEmpty())return result;
        List<Map<String,Object>> questions=jdbc.queryForList("SELECT * FROM question WHERE id IN ("+marks(candidates)+") ORDER BY id"+suffix,candidates.toArray());
        List<Object> others=new ArrayList<>(candidates);others.add(pid);
        Set<Long> shared=new HashSet<>(jdbc.queryForList("SELECT question_id FROM exam_paper_question WHERE question_id IN ("+marks(candidates)+") AND paper_id<>?"+suffix,Long.class,others.toArray()));
        Set<Long> answered=new HashSet<>(jdbc.queryForList("SELECT question_id FROM exam_answer WHERE question_id IN ("+marks(candidates)+")"+suffix,Long.class,candidates.toArray()));
        for(Map<String,Object> q:questions){
            long id=number(q.get("id"));String reason=null;
            if(!owned.contains(id))reason="普通题目或旧副本无明确来源标记，保留";
            else if(!"PRIVATE".equals(q.get("visibility")))reason="已公开的副本，保留";
            else if(!Objects.equals(q.get("created_by"),paper.get("created_by")))reason="题目归属已变化，保留";
            else if(shared.contains(id)||answered.contains(id))reason="其他试卷或答卷仍引用，保留";
            if(reason==null)result.deleted.add(q);
            else {Map<String,Object> item=new LinkedHashMap<>();item.put("id",id);item.put("reason",reason);result.retained.add(item);}
        }
        result.tables.put("exam_paper",Collections.singletonList(paper));result.tables.put("exam_paper_question",result.links);result.tables.put("question",result.deleted);
        List<Long> deleted=result.deleted.stream().map(r->number(r.get("id"))).collect(Collectors.toList());
        for(String table:Arrays.asList("question_option","question_knowledge"))result.tables.put(table,deleted.isEmpty()?Collections.emptyList():jdbc.queryForList("SELECT * FROM "+table+" WHERE question_id IN ("+marks(deleted)+") ORDER BY id"+suffix,deleted.toArray()));
        List<Map<String,Object>> trash=new ArrayList<>(jdbc.queryForList("SELECT * FROM resource_trash WHERE resource_type='papers' AND resource_id=?"+suffix,pid));
        if(!deleted.isEmpty())trash.addAll(jdbc.queryForList("SELECT * FROM resource_trash WHERE resource_type='questions' AND resource_id IN ("+marks(deleted)+")"+suffix,deleted.toArray()));
        result.tables.put("resource_trash",trash);return result;
    }

    public void removeCopies(Plan plan) {
        if(plan.deleted.isEmpty())return;
        List<Long> ids=plan.deleted.stream().map(r->number(r.get("id"))).collect(Collectors.toList());String marks=marks(ids);
        for(String child:Arrays.asList("question_option","question_knowledge"))jdbc.update("DELETE FROM "+child+" WHERE question_id IN ("+marks+")",ids.toArray());
        jdbc.update("DELETE FROM resource_trash WHERE resource_type='questions' AND resource_id IN ("+marks+")",ids.toArray());
        jdbc.update("DELETE FROM question WHERE id IN ("+marks+")",ids.toArray());
    }
}
