package com.exam.controller;

import com.exam.common.Result;
import com.exam.service.CascadeCleanupService;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@RestController @RequiredArgsConstructor
@RequestMapping("/api/cleanup/{type:users|students|classes|exams|knowledge}")
public class CleanupController {
    private final CascadeCleanupService cleanup;
    @Data public static class Request {private List<Long> ids;private String planToken;private String confirmation;}
    @PostMapping("/preview") public Result<Map<String,Object>> preview(@PathVariable String type,@RequestBody Request request){return Result.ok(cleanup.preview(type,request.getIds()));}
    @PostMapping("/execute") public Result<Map<String,Object>> execute(@PathVariable String type,@RequestBody Request request){return Result.ok(cleanup.execute(type,request.getIds(),request.getPlanToken(),request.getConfirmation()));}
}
