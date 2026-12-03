package com.exam.controller;

import com.exam.common.Result;
import com.exam.service.*;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController @RequiredArgsConstructor
public class LifecycleController {
    private final ResourceLifecycleService resources;
    private final AccountRetirementService accounts;
    private final ExamManageService exams;
    @GetMapping("/api/users/transfer-targets") public Result<java.util.List<Map<String,Object>>> targets(){return Result.ok(accounts.targets());}
    @Data public static class Request {private String confirmation;private String username;private Long targetUserId;private Long classId;}
    @GetMapping("/api/lifecycle/{type:questions|papers|exams}/{id}/references") public Result<Map<String,Object>> references(@PathVariable String type,@PathVariable Long id){return Result.ok(resources.references(type,id));}
    @PostMapping("/api/lifecycle/{type:questions|papers|exams}/{id}/{action:retire|enable|trash|restore}") public Result<Void> state(@PathVariable String type,@PathVariable Long id,@PathVariable String action){resources.state(type,id,action);return Result.ok();}
    @PostMapping("/api/lifecycle/{type:questions|papers}/{id}/copy") public Result<Long> copy(@PathVariable String type,@PathVariable Long id){return Result.ok(resources.copy(type,id));}
    @PostMapping("/api/lifecycle/{type:questions|papers|exams}/{id}/purge") public Result<Map<String,Object>> purge(@PathVariable String type,@PathVariable Long id,@RequestBody Request req){return Result.ok(resources.purge(type,id,req.getConfirmation()));}
    @GetMapping("/api/lifecycle/papers/{id}/purge-preview") public Result<Map<String,Object>> paperPurgePreview(@PathVariable Long id){return Result.ok(resources.paperPurgePreview(id));}
    @DeleteMapping("/api/exams/{id}") public Result<Void> trashExam(@PathVariable Long id){resources.state("exams",id,"trash");return Result.ok();}
    @PostMapping("/api/exams/{id}/release-audience") public Result<Void> release(@PathVariable Long id){exams.releaseAudience(id);return Result.ok();}
    @PostMapping("/api/users/{id}/retire") public Result<Void> retireUser(@PathVariable Long id,@RequestBody Request req){accounts.retire(id,false,req.getConfirmation());return Result.ok();}
    @PostMapping("/api/students/{id}/retire") public Result<Void> retireStudent(@PathVariable Long id,@RequestBody Request req){accounts.retire(id,true,req.getConfirmation());return Result.ok();}
    @PostMapping("/api/users/{id}/restore-retired") public Result<Void> restoreUser(@PathVariable Long id,@RequestBody Request req){accounts.restore(id,req.getUsername(),req.getClassId());return Result.ok();}
    @PostMapping("/api/users/{id}/transfer-content") public Result<Void> transferUser(@PathVariable Long id,@RequestBody Request req){accounts.transfer(id,req.getTargetUserId());return Result.ok();}
}
