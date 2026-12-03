package com.exam.service;

import com.exam.common.BizException;
import com.exam.dto.StudentImportRow;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** 学生 Excel 模板与解析共用同一组列定义，避免模板和导入规则脱节。 */
@Service
public class StudentExcelService {
    private static final List<String> HEADERS = Arrays.asList("学号", "姓名", "部门", "班级", "手机", "邮箱", "初始密码");
    private static final int MAX_IMPORT_ROWS = 2000;

    public void writeTemplate(OutputStream out) throws IOException {
        try (Workbook workbook = new XSSFWorkbook()) {
            Sheet students = workbook.createSheet("学生导入");
            Row header = students.createRow(0);
            CellStyle headerStyle = workbook.createCellStyle();
            headerStyle.setFillForegroundColor(IndexedColors.PALE_BLUE.getIndex());
            headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            Font bold = workbook.createFont();
            bold.setBold(true);
            headerStyle.setFont(bold);
            CellStyle textStyle = workbook.createCellStyle();
            textStyle.setDataFormat(workbook.createDataFormat().getFormat("@"));
            for (int i = 0; i < HEADERS.size(); i++) {
                Cell cell = header.createCell(i);
                cell.setCellValue(HEADERS.get(i));
                cell.setCellStyle(headerStyle);
                students.setColumnWidth(i, (i == 0 || i == 4 || i == 6 ? 22 : 18) * 256);
                students.setDefaultColumnStyle(i, textStyle);
            }
            students.createFreezePane(0, 1);

            Sheet guide = workbook.createSheet("填写说明");
            List<String[]> notes = Arrays.asList(
                    new String[]{"列名", "填写说明"},
                    new String[]{"学号", "必填，不能与已有学生重复；作为登录账号，请按文本填写以保留前导零。"},
                    new String[]{"姓名", "必填。"},
                    new String[]{"部门", "选填。"},
                    new String[]{"班级", "必填，须与班级管理中已启用的班级名称完全一致。"},
                    new String[]{"手机", "必填，有效的11位手机号，请按文本填写。"},
                    new String[]{"邮箱", "选填。"},
                    new String[]{"导入规则", "只读取第一个工作表；每行一位学生。空行不导入，已有学号会跳过。"},
                    new String[]{"初始密码", "必填，8–72位，UTF-8编码不超过72字节；请按文本填写，保留前导零，不支持公式。学生导入后直接使用学号或姓名和此密码登录，同名时请用学号；已有账号不会被覆盖或重置。"}
            );
            for (int i = 0; i < notes.size(); i++) {
                Row row = guide.createRow(i);
                String[] note = notes.get(i);
                row.createCell(0).setCellValue(note[0]);
                row.createCell(1).setCellValue(note[1]);
                if (i == 0) {
                    row.getCell(0).setCellStyle(headerStyle);
                    row.getCell(1).setCellStyle(headerStyle);
                }
            }
            guide.setColumnWidth(0, 18 * 256);
            guide.setColumnWidth(1, 76 * 256);
            guide.createFreezePane(0, 1);
            workbook.write(out);
        }
    }

    public List<StudentImportRow> readRows(MultipartFile file) {
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(Locale.ROOT);
        if (!(name.endsWith(".xlsx") || name.endsWith(".xls"))) {
            throw new BizException("请上传 .xlsx 或 .xls 文件");
        }
        if (file.isEmpty()) {
            throw new BizException("文件为空，请选择填写后的学生模板");
        }
        try (Workbook workbook = WorkbookFactory.create(file.getInputStream())) {
            Sheet sheet = workbook.getSheetAt(0);
            DataFormatter formatter = new DataFormatter(Locale.CHINA);
            validateHeader(sheet.getRow(0), formatter);
            List<StudentImportRow> rows = new ArrayList<>();
            for (Row row : sheet) {
                if (row.getRowNum() == 0) continue;
                String[] values = new String[HEADERS.size()];
                boolean hasValue = false;
                for (int col = 0; col < values.length; col++) {
                    values[col] = cellText(row.getCell(col), formatter);
                    hasValue |= !values[col].isEmpty();
                }
                if (!hasValue) continue;
                StudentImportRow student = new StudentImportRow();
                student.setExcelRowNo(row.getRowNum() + 1);
                student.setStudentNo(values[0]);
                student.setName(values[1]);
                student.setDepartment(values[2]);
                student.setClassName(values[3]);
                student.setPhone(values[4]);
                student.setEmail(values[5]);
                Cell password = row.getCell(6);
                student.setPasswordFormula(password != null && password.getCellType() == org.apache.poi.ss.usermodel.CellType.FORMULA);
                // Passwords are exact input: never trim, calculate a formula, or generate a replacement.
                student.setPassword(password == null ? "" : formatter.formatCellValue(password));
                rows.add(student);
                if (rows.size() > MAX_IMPORT_ROWS) {
                    throw new BizException("一次最多导入 " + MAX_IMPORT_ROWS + " 行，请拆分文件");
                }
            }
            if (rows.isEmpty()) {
                throw new BizException("模板中没有学生数据，请从第二行开始填写");
            }
            return rows;
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException("无法读取 Excel 文件，请使用下载的模板填写后上传");
        }
    }

    private void validateHeader(Row row, DataFormatter formatter) {
        for (int i = 0; i < HEADERS.size(); i++) {
            String actual = row == null ? "" : cellText(row.getCell(i), formatter);
            if (!HEADERS.get(i).equals(actual) && !(i == 6 && "密码".equals(actual))) {
                throw new BizException("表头不匹配，请下载包含初始密码的最新模板，首行依次为：" + String.join("、", HEADERS));
            }
        }
    }

    private String cellText(Cell cell, DataFormatter formatter) {
        return cell == null ? "" : formatter.formatCellValue(cell).trim();
    }
}
