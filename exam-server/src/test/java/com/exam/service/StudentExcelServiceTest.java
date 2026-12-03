package com.exam.service;

import com.exam.common.BizException;
import com.exam.dto.StudentImportRow;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StudentExcelServiceTest {
    private final StudentExcelService excel = new StudentExcelService();

    @Test
    void downloadedTemplateCanBeFilledAndReadWithoutLosingLeadingZeroes() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        excel.writeTemplate(out);
        ByteArrayOutputStream filled = new ByteArrayOutputStream();
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(out.toByteArray()))) {
            Sheet sheet = workbook.getSheetAt(0);
            assertEquals("学生导入", sheet.getSheetName());
            assertEquals("学号", sheet.getRow(0).getCell(0).getStringCellValue());
            assertEquals("邮箱", sheet.getRow(0).getCell(5).getStringCellValue());
            assertEquals("初始密码", sheet.getRow(0).getCell(6).getStringCellValue());
            assertEquals("@", sheet.getColumnStyle(6).getDataFormatString());
            assertEquals("填写说明", workbook.getSheetAt(1).getSheetName());
            Row student = sheet.createRow(1);
            student.createCell(0).setCellValue("00123");
            student.createCell(1).setCellValue("张三");
            student.createCell(4).setCellValue("013800000000");
            student.createCell(6).setCellValue("00012345");
            workbook.write(filled);
        }
        List<StudentImportRow> rows = excel.readRows(file(filled.toByteArray()));
        assertEquals(1, rows.size());
        assertEquals(2, rows.get(0).getExcelRowNo());
        assertEquals("00123", rows.get(0).getStudentNo());
        assertEquals("张三", rows.get(0).getName());
        assertEquals("013800000000", rows.get(0).getPhone());
        assertEquals("00012345", rows.get(0).getPassword());
    }

    @Test
    void wrongHeaderShowsTemplateGuidance() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        excel.writeTemplate(out);
        ByteArrayOutputStream changed = new ByteArrayOutputStream();
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(out.toByteArray()))) {
            workbook.getSheetAt(0).getRow(0).getCell(0).setCellValue("编号");
            workbook.write(changed);
        }
        BizException error = assertThrows(BizException.class, () -> excel.readRows(file(changed.toByteArray())));
        assertTrue(error.getMessage().contains("表头不匹配"));
    }

    @Test
    void emptyTemplateAsksForStudentRows() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        excel.writeTemplate(out);
        BizException error = assertThrows(BizException.class, () -> excel.readRows(file(out.toByteArray())));
        assertTrue(error.getMessage().contains("没有学生数据"));
    }

    private MockMultipartFile file(byte[] content) {
        return new MockMultipartFile("file", "学生导入模板.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", content);
    }
    @Test void passwordsKeepExactWhitespaceAndFormulaIsFlagged() throws Exception {
        ByteArrayOutputStream template=new ByteArrayOutputStream();excel.writeTemplate(template);
        ByteArrayOutputStream filled=new ByteArrayOutputStream();
        try(Workbook book=WorkbookFactory.create(new ByteArrayInputStream(template.toByteArray()))){
            Row a=book.getSheetAt(0).createRow(1);a.createCell(0).setCellValue("00123");a.createCell(6).setCellValue("  Abc12345  ");
            Row b=book.getSheetAt(0).createRow(2);b.createCell(0).setCellValue("00124");b.createCell(6).setCellFormula("1+23456789");book.write(filled);
        }
        List<StudentImportRow> rows=excel.readRows(file(filled.toByteArray()));
        assertEquals("  Abc12345  ",rows.get(0).getPassword());assertTrue(rows.get(1).isPasswordFormula());
        assertTrue(!rows.get(0).toString().contains("Abc12345"));
    }
    @Test void xlsAndPasswordAliasAreAcceptedButOldSixColumnTemplateNeedsUpgrade() throws Exception {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        try(Workbook book=new org.apache.poi.hssf.usermodel.HSSFWorkbook()){
            Sheet sheet=book.createSheet();Row header=sheet.createRow(0);String[] cols={"学号","姓名","部门","班级","手机","邮箱","密码"};
            for(int i=0;i<cols.length;i++)header.createCell(i).setCellValue(cols[i]);Row r=sheet.createRow(1);r.createCell(0).setCellValue("00001");r.createCell(6).setCellValue("00001234");book.write(out);
        }
        assertEquals("00001234",excel.readRows(new MockMultipartFile("file","students.xls","application/vnd.ms-excel",out.toByteArray())).get(0).getPassword());
        ByteArrayOutputStream old=new ByteArrayOutputStream();
        try(Workbook book=WorkbookFactory.create(new ByteArrayInputStream(out.toByteArray()))){book.getSheetAt(0).getRow(0).removeCell(book.getSheetAt(0).getRow(0).getCell(6));book.write(old);}
        assertTrue(assertThrows(BizException.class,()->excel.readRows(new MockMultipartFile("file","old.xls","application/vnd.ms-excel",old.toByteArray()))).getMessage().contains("初始密码"));
    }
}
