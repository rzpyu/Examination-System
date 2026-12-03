package com.exam.controller;

import com.exam.common.Result;
import com.exam.dto.BatchDeleteRequest;
import com.exam.service.BatchDeleteService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class BatchDeleteController {
    private final BatchDeleteService service;
    private final com.exam.service.DeletionWorkflowService workflow;
    @PostMapping("/api/{type:users|students|classes}/batch-delete/preview")
    public Result<com.exam.service.DeletionWorkflowService.Report> preview(@PathVariable String type,@RequestBody BatchDeleteRequest req) {return Result.ok(workflow.preview(type,req));}
    @PostMapping("/api/{type:users|students|classes}/batch-delete/execute")
    public Result<com.exam.service.DeletionWorkflowService.Report> execute(@PathVariable String type,@RequestBody BatchDeleteRequest req) {return Result.ok(workflow.execute(type,req));}
    @PostMapping("/api/users/batch-delete")
    public Result<BatchDeleteService.DeleteResult> users(@RequestBody BatchDeleteRequest req) { return Result.ok(service.delete("users",req)); }
    @PostMapping("/api/students/batch-delete")
    public Result<BatchDeleteService.DeleteResult> students(@RequestBody BatchDeleteRequest req) { return Result.ok(service.delete("students",req)); }
    @PostMapping("/api/classes/batch-delete")
    public Result<BatchDeleteService.DeleteResult> classes(@RequestBody BatchDeleteRequest req) { return Result.ok(service.delete("classes",req)); }
}
