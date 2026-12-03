package com.exam.util;

import com.exam.common.BizException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import java.util.*;

/** Typed, bounded metadata. Commands are compared as text and are never executed. */
public final class QuestionExtras {
    private static final ObjectMapper JSON = new ObjectMapper();
    @Data public static class CommandRule {
        private String mode = "TRIM";
        private List<String> alternatives = new ArrayList<>();
    }
    public static String encode(Object value) {
        try { return JSON.writeValueAsString(value); } catch(Exception e) { throw new IllegalStateException(e); }
    }
    public static CommandRule rule(String value) {
        if(value==null || value.isEmpty() || "{}".equals(value))return new CommandRule();
        try { return JSON.readValue(value,CommandRule.class); } catch(Exception e) { throw new IllegalStateException("Invalid stored command rule",e); }
    }
    public static List<String> ids(String value) {
        if(value==null || value.isEmpty())return new ArrayList<>();
        try { return JSON.readValue(value,new TypeReference<List<String>>(){}); } catch(Exception e) { throw new IllegalStateException("Invalid stored image IDs",e); }
    }
    public static CommandRule validateRule(CommandRule rule, String answer) {
        if(answer==null || answer.trim().isEmpty() || answer.length()>8000)throw new BizException("命令标准答案须为1至8000字");
        if(rule==null)rule=new CommandRule();
        if(!Arrays.asList("EXACT","TRIM").contains(rule.getMode()))throw new BizException("命令判定规则仅支持精确匹配或忽略首尾空白");
        if(rule.getAlternatives()==null)rule.setAlternatives(new ArrayList<>());
        if(rule.getAlternatives().size()>10)throw new BizException("等价命令最多10条");
        for(String a:rule.getAlternatives())if(a==null || a.trim().isEmpty() || a.length()>2000)throw new BizException("每条等价命令须为1至2000字");
        return rule;
    }
    public static boolean matchCommand(String student,String correct,String ruleJson) {
        if(student==null || student.trim().isEmpty())return false;
        CommandRule rule=rule(ruleJson);
        List<String> accepted=new ArrayList<>();accepted.add(correct);if(rule.getAlternatives()!=null)accepted.addAll(rule.getAlternatives());
        for(String value:accepted) {
            if(value==null)continue;
            if("EXACT".equals(rule.getMode()) ? student.equals(value) : student.trim().equals(value.trim()))return true;
        }
        return false;
    }
}
