package com.exam.service;

import com.exam.common.BizException;
import com.exam.dto.QuestionSaveRequest;
import com.exam.entity.*;
import com.exam.mapper.*;
import com.exam.security.SecurityUtils;
import com.exam.util.QuestionTypes;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import java.io.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.*;

/** Standalone exam questions are private PAPER records and never enter bank selection. */
@Service
@RequiredArgsConstructor
public class FixedPaperImportService {
    private final QuestionService questions;
    private final ExamPaperMapper papers;
    private final ExamPaperQuestionMapper items;
    private final OperLogService logs;
    private static final String[] HEAD={"题型","题干","选项A","选项B","选项C","选项D","选项E","选项F","正确答案","分值","难度","解析"};
    @Data public static class PreviewRow { private int rowNo; private QuestionSaveRequest question; private String error; }
    @Data public static class Preview { private String format; private List<PreviewRow> rows=new ArrayList<>(); private int validCount; private int errorCount; }
    @Data public static class CreateRequest { private String paperName; private BigDecimal passScore; private String format; private List<QuestionSaveRequest> questions; }

    public Preview preview(MultipartFile file) {
        String name=Optional.ofNullable(file.getOriginalFilename()).orElse("").toLowerCase(Locale.ROOT);
        if(file.isEmpty() || file.getSize()>10*1024*1024) throw new BizException("文件须非空且不超过10MB");
        if(!(name.endsWith(".xlsx")||name.endsWith(".xls")||name.endsWith(".docx"))) throw new BizException("支持 Excel .xlsx/.xls 和 Word .docx；旧版 .doc 请另存为 .docx");
        Preview result=new Preview(); result.setFormat(name.endsWith(".docx")?"WORD":"EXCEL");
        List<Map<String,String>> raw;
        try(InputStream in=file.getInputStream()) { raw=name.endsWith(".docx")?readWord(in):readExcel(in); }
        catch(BizException e){throw e;} catch(Exception e){throw new BizException("无法解析文件，请使用模板或检查文件格式");}
        if(raw.isEmpty() || raw.size()>200) throw new BizException("试卷须有1至200道文字题目；图片/扫描件请先转换为文字");
        for(int i=0;i<raw.size();i++) {
            PreviewRow row=new PreviewRow(); row.setRowNo(i+1);
            try { QuestionSaveRequest q=convert(raw.get(i)); questions.validateContent(q); row.setQuestion(q); result.validCount++; }
            catch(Exception e){row.setError(e instanceof BizException?e.getMessage():"题型、分值或答案格式有误");result.errorCount++;}
            result.rows.add(row);
        }
        return result;
    }

    @Transactional
    public Long create(CreateRequest req) {
        if(req.getPaperName()==null||req.getPaperName().trim().isEmpty()||req.getPaperName().length()>200) throw new BizException("请填写200字以内试卷名称");
        if(req.getQuestions()==null||req.getQuestions().isEmpty()||req.getQuestions().size()>200) throw new BizException("试卷须有1至200道题");
        if(!Arrays.asList("WORD","EXCEL").contains(req.getFormat())) throw new BizException("导入来源无效");
        for(QuestionSaveRequest q:req.getQuestions()) { if(q==null) throw new BizException("题目不能为空");questions.validateContent(q); }
        BigDecimal total=req.getQuestions().stream().map(q->q.getDefaultScore()==null?BigDecimal.ONE:q.getDefaultScore()).reduce(BigDecimal.ZERO,BigDecimal::add);
        if(req.getPassScore()!=null&&(req.getPassScore().signum()<0||req.getPassScore().compareTo(total)>0)) throw new BizException("及格分须在0至总分之间");
        ExamPaper paper=new ExamPaper();paper.setPaperName(req.getPaperName().trim());paper.setPaperType("FIXED");paper.setOrigin("IMPORT_"+req.getFormat());paper.setTotalScore(total);paper.setPassScore(req.getPassScore()==null?total.multiply(new BigDecimal("0.6")):req.getPassScore());paper.setQuestionCount(req.getQuestions().size());paper.setStatus(1);paper.setCreatedBy(SecurityUtils.requireUser().getUserId());paper.setCreatedAt(LocalDateTime.now());paper.setUpdatedAt(LocalDateTime.now());papers.insert(paper);
        int seq=1;
        for(QuestionSaveRequest q:req.getQuestions()) {
            q.setId(null);Long id=questions.saveImported(q);
            ExamPaperQuestion item=new ExamPaperQuestion();item.setPaperId(paper.getId());item.setQuestionId(id);item.setQuestionScore(q.getDefaultScore()==null?BigDecimal.ONE:q.getDefaultScore());item.setSortNo(seq++);items.insert(item);
        }
        logs.log("导入固定试卷", "paperId="+paper.getId()+", format="+req.getFormat()+", questions="+req.getQuestions().size());
        return paper.getId();
    }

    private List<Map<String,String>> readExcel(InputStream in) throws IOException {
        try(Workbook book=WorkbookFactory.create(in)) {
            Sheet sheet=book.getSheetAt(0); if(sheet.getPhysicalNumberOfRows()>202) throw new BizException("最多导入200道题");
            List<Map<String,String>> result=new ArrayList<>();DataFormatter fmt=new DataFormatter();Row header=sheet.getRow(sheet.getFirstRowNum());
            if(header==null) return result;
            for(int n=header.getRowNum()+1;n<=sheet.getLastRowNum();n++) {
                Row row=sheet.getRow(n);if(row==null)continue;Map<String,String> m=new LinkedHashMap<>();
                for(int c=0;c<header.getLastCellNum();c++)m.put(fmt.formatCellValue(header.getCell(c)).trim(),fmt.formatCellValue(row.getCell(c)).trim());
                if(m.values().stream().anyMatch(v->!v.isEmpty()))result.add(m);
            }
            return result;
        }
    }
    private List<Map<String,String>> readWord(InputStream in) throws IOException {
        try(XWPFDocument doc=new XWPFDocument(in)) {
            List<Map<String,String>> result=new ArrayList<>();
            for(XWPFTable table:doc.getTables()) {
                if(table.getRows().isEmpty())continue;List<XWPFTableCell> header=table.getRow(0).getTableCells();
                if(header.stream().noneMatch(c->c.getText().trim().equals("题干")))continue;
                for(int r=1;r<table.getNumberOfRows();r++) {
                    Map<String,String> m=new LinkedHashMap<>();List<XWPFTableCell> cells=table.getRow(r).getTableCells();
                    for(int c=0;c<Math.min(header.size(),cells.size());c++)m.put(header.get(c).getText().trim(),cells.get(c).getText().trim());
                    if(m.values().stream().anyMatch(v->!v.isEmpty()))result.add(m);
                    if(result.size()>200)throw new BizException("最多导入200道题");
                }
            }
            if(!result.isEmpty())return result;
            String type=null;Map<String,String> current=null;
            Pattern number=Pattern.compile("^\\d+[.．、)）]\\s*(.+)$"), option=Pattern.compile("^([A-H])[.．、)）]\\s*(.+)$");
            if(doc.getParagraphs().size()>5000) throw new BizException("文档过长，请拆分试卷");
            for(XWPFParagraph p:doc.getParagraphs()) {
                String t=p.getText().trim();if(t.isEmpty())continue;
                String heading=t.replaceAll("^[一二三四五六七八九十]+[、.．]\\s*","").replace("【","").replace("】","");
                if(QuestionTypes.fromLabel(heading)!=null){type=QuestionTypes.fromLabel(heading);continue;}
                Matcher n=number.matcher(t); boolean newQuestion=n.matches()||t.startsWith("题干：")||t.startsWith("题干:");
                if(newQuestion){
                    if(current!=null)result.add(current);current=new LinkedHashMap<>();
                    String stem=n.matches()?n.group(1):t.substring(3);Matcher embedded=Pattern.compile("^【([^】]+)】(.*)$").matcher(stem);
                    if(embedded.matches()){type=QuestionTypes.fromLabel(embedded.group(1));stem=embedded.group(2);}
                    current.put("题型",type==null?"":type);current.put("题干",stem);continue;
                }
                if(current==null)continue;
                Matcher o=option.matcher(t);
                if(o.matches()){current.put("选项"+o.group(1),o.group(2));continue;}
                Matcher field=Pattern.compile("^(题型|正确答案|参考答案|答案|分值|默认分值|难度|解析)[:：]\\s*(.*)$").matcher(t);
                if(field.matches()) {String key=field.group(1);if(key.equals("答案")||key.equals("参考答案"))key="正确答案";current.put(key,field.group(2));}
                else current.put("题干",current.get("题干")+"\n"+t);
                if(result.size()>200)throw new BizException("最多导入200道题");
            }
            if(current!=null)result.add(current);return result;
        }
    }
    private String text(Map<String,String> m,String... names) {for(String name:names)if(m.containsKey(name))return m.get(name).trim();return "";}
    private QuestionSaveRequest convert(Map<String,String> m) {
        QuestionSaveRequest q=new QuestionSaveRequest();String type=QuestionTypes.fromLabel(text(m,"题型","题目类型"));if(type==null)throw new BizException("题型不识别，请填写单选/多选/判断/填空/简答/关键词解释/命令考察");
        q.setQuestionType(type);q.setContent(text(m,"题干","题目"));q.setAnalysis(text(m,"解析"));String score=text(m,"分值","默认分值");q.setDefaultScore(score.isEmpty()?QuestionTypes.defaultScore(type):new BigDecimal(score));String difficulty=text(m,"难度");q.setDifficulty(difficulty.isEmpty()?1:new BigDecimal(difficulty).intValueExact());
        String answer=text(m,"正确答案","答案","参考答案");q.setCorrectAnswer(answer);q.setVisibility("PRIVATE");
        if(QuestionTypes.isChoice(type)) {
            if("JUDGE".equals(type)) {String a=answer.toUpperCase(Locale.ROOT);if(Arrays.asList("对","正确","是","TRUE","T","A").contains(a))answer="A";else if(Arrays.asList("错","错误","否","FALSE","F","B").contains(a))answer="B";}
            Set<String> keys=new LinkedHashSet<>();for(char c:answer.replaceAll("[\\s,，、;；]+","").toUpperCase(Locale.ROOT).toCharArray())keys.add(String.valueOf(c));
            List<QuestionSaveRequest.OptionItem> options=new ArrayList<>();
            for(char c='A';c<='H';c++) {
                String content=text(m,"选项"+c);if(content.isEmpty()&&"JUDGE".equals(type)&&(c=='A'||c=='B'))content=c=='A'?"正确":"错误";
                if(content.isEmpty())continue;QuestionSaveRequest.OptionItem o=new QuestionSaveRequest.OptionItem();o.setOptionKey(String.valueOf(c));o.setOptionContent(content);o.setIsCorrect(keys.contains(String.valueOf(c))?1:0);o.setSortNo(options.size()+1);options.add(o);
            }
            Set<String> present=new HashSet<>();options.forEach(o->present.add(o.getOptionKey()));if(!present.containsAll(keys))throw new BizException("正确答案包含不存在的选项");q.setOptions(options);
        }
        return q;
    }
    public void template(String format,OutputStream out) throws IOException {
        String[] sample={"单选题","Linux 中查看当前目录的命令是？","pwd","cd","ls","whoami","","","A","5","1","pwd 输出当前工作目录"};
        if("WORD".equals(format)) {
            try(XWPFDocument doc=new XWPFDocument()) {
                doc.createParagraph().createRun().setText("固定试卷导入模板（删除示例后填写，每行一题；不需要知识点）");
                for(String line:Arrays.asList("【单选题】","1. Linux 中查看当前目录的命令是？","A. pwd","B. cd","C. ls","D. whoami","答案：A","分值：5","难度：1","解析：pwd 输出当前工作目录")) {
                    org.apache.poi.xwpf.usermodel.XWPFRun run=doc.createParagraph().createRun();run.setFontSize(12);run.setText(line);
                }
                doc.write(out);
            }
        } else try(Workbook book=new XSSFWorkbook()) {
            Sheet sheet=book.createSheet("固定试卷");Row header=sheet.createRow(0),row=sheet.createRow(1);for(int i=0;i<HEAD.length;i++){header.createCell(i).setCellValue(HEAD[i]);row.createCell(i).setCellValue(sample[i]);sheet.setColumnWidth(i,(i==1?50:18)*256);}sheet.createFreezePane(0,1);book.write(out);
        }
    }
}
