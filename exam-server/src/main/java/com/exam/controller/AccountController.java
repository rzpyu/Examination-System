package com.exam.controller;

import com.exam.common.PageResult;
import com.exam.common.Result;
import com.exam.dto.StudentSaveRequest;
import com.exam.dto.UserSaveRequest;
import com.exam.entity.Student;
import com.exam.entity.SysUser;
import com.exam.service.AccountService;
import com.exam.service.StudentExcelService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** 管理员/教师：用户账号与学生档案（学号即登录名）。 */
@RestController
@RequiredArgsConstructor
public class AccountController {
    private final AccountService accountService;
    private final StudentExcelService studentExcelService;
    private final com.exam.service.UserBatchStatusService batchStatusService;
    private final com.exam.service.StudentTransferService transferService;

    @PostMapping("/api/students/batch-transfer")
    public Result<java.util.Map<String,Object>> transfer(@RequestBody com.exam.service.StudentTransferService.Request req) {return Result.ok(transferService.transfer(req));}

    @PostMapping("/api/users/batch-status")
    public Result<com.exam.service.UserBatchStatusService.StatusResult> batchStatus(@RequestBody com.exam.dto.UserBatchStatusRequest req) {
        return Result.ok(batchStatusService.update(req));
    }

    @PostMapping("/api/students/batch-status")
    public Result<com.exam.service.UserBatchStatusService.StatusResult> batchStudentStatus(@RequestBody com.exam.dto.UserBatchStatusRequest req) {return Result.ok(batchStatusService.updateStudents(req));}

    @GetMapping("/api/users")
    public Result<PageResult<SysUser>> users(@RequestParam(defaultValue = "1") long page,
                                             @RequestParam(defaultValue = "10") long size,
                                             @RequestParam(required = false) String keyword,
                                             @RequestParam(required = false) String role,
                                             @RequestParam(required = false) Long classId) {
        return Result.ok(accountService.pageUsers(page, size, keyword, role, classId));
    }

    @PostMapping("/api/users")
    public Result<Void> createUser(@RequestBody UserSaveRequest req) {
        req.setId(null);
        accountService.saveUser(req);
        return Result.ok();
    }

    @PutMapping("/api/users/{id}")
    public Result<Void> updateUser(@PathVariable Long id, @RequestBody UserSaveRequest req) {
        req.setId(id);
        accountService.saveUser(req);
        return Result.ok();
    }

    @GetMapping("/api/students")
    public Result<PageResult<Student>> students(@RequestParam(defaultValue = "1") long page,
                                                @RequestParam(defaultValue = "10") long size,
                                                @RequestParam(required = false) String keyword,
                                                @RequestParam(required = false) String className,
                                                @RequestParam(required = false) Long classId) {
        return Result.ok(accountService.pageStudents(page, size, keyword, className, classId));
    }

    @GetMapping("/api/students/options")
    public Result<List<Student>> studentOptions() {
        return Result.ok(accountService.listStudents());
    }

    @PostMapping("/api/students")
    public Result<Void> createStudent(@RequestBody StudentSaveRequest req) {
        req.setId(null);
        accountService.saveStudent(req);
        return Result.ok();
    }

    @PutMapping("/api/students/{id}")
    public Result<Void> updateStudent(@PathVariable Long id, @RequestBody StudentSaveRequest req) {
        req.setId(id);
        accountService.saveStudent(req);
        return Result.ok();
    }

    @DeleteMapping("/api/students/{id}")
    public Result<Void> deleteStudent(@PathVariable Long id) {
        accountService.deleteStudent(id);
        return Result.ok();
    }

    @GetMapping("/api/students/import-template")
    public void studentImportTemplate(HttpServletResponse response) throws IOException {
        String name = URLEncoder.encode("学生导入模板.xlsx", StandardCharsets.UTF_8.name()).replace("+", "%20");
        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setHeader("Content-Disposition", "attachment;filename=" + name + ";filename*=UTF-8''" + name);
        response.setHeader("Access-Control-Expose-Headers", "Content-Disposition");
        studentExcelService.writeTemplate(response.getOutputStream());
    }

    @PostMapping("/api/students/import")
    public Result<AccountService.ImportResult> importStudents(@RequestParam("file") MultipartFile file) {
        return Result.ok(accountService.importStudents(studentExcelService.readRows(file)));
    }
}
