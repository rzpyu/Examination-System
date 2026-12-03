package com.exam.controller;
import com.exam.common.Result;
import com.exam.entity.SchoolClass;
import com.exam.service.SchoolClassService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequiredArgsConstructor
public class SchoolClassController {
    private final SchoolClassService service;
    @org.springframework.beans.factory.annotation.Value("${exam.registration-enabled:false}") private boolean registrationEnabled;
    @GetMapping("/api/classes") public Result<List<SchoolClassService.ClassVO>> list() { return Result.ok(service.list()); }
    @GetMapping("/api/classes/options") public Result<List<SchoolClass>> options() { return Result.ok(service.options()); }
    @GetMapping("/api/auth/classes") public Result<List<java.util.Map<String,Object>>> registrationOptions() {
        if(!registrationEnabled) throw new com.exam.common.BizException(403,"自助注册已关闭");
        return Result.ok(service.options().stream().map(c->{java.util.Map<String,Object> row=new java.util.LinkedHashMap<>();row.put("id",c.getId());row.put("className",c.getClassName());return row;}).collect(java.util.stream.Collectors.toList()));
    }
    @PostMapping("/api/classes") public Result<Long> create(@RequestBody SchoolClass req) { req.setId(null); return Result.ok(service.save(req)); }
    @PutMapping("/api/classes/{id}") public Result<Long> update(@PathVariable Long id,@RequestBody SchoolClass req) { req.setId(id); return Result.ok(service.save(req)); }
}
