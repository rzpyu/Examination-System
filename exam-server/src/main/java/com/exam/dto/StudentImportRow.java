package com.exam.dto;

import com.alibaba.excel.annotation.ExcelProperty;
import com.alibaba.excel.annotation.ExcelIgnore;
import lombok.Data;

@Data
/** Excel 导入学生的列：学号、姓名、部门、班级、手机、邮箱、初始密码。 */
public class StudentImportRow {
    @ExcelIgnore
    private Integer excelRowNo;
    @ExcelProperty("学号")
    private String studentNo;
    @ExcelProperty("姓名")
    private String name;
    @ExcelProperty("部门")
    private String department;
    @ExcelProperty("班级")
    private String className;
    @ExcelProperty("手机")
    private String phone;
    @ExcelProperty("邮箱")
    private String email;
    @ExcelProperty("初始密码")
    @lombok.ToString.Exclude
    @com.fasterxml.jackson.annotation.JsonProperty(access=com.fasterxml.jackson.annotation.JsonProperty.Access.WRITE_ONLY)
    private String password;
    @ExcelIgnore
    @com.fasterxml.jackson.annotation.JsonIgnore
    private boolean passwordFormula;
}
