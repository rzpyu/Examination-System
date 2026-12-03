package com.exam.controller;
import com.exam.common.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
@RestController @RequiredArgsConstructor
public class HealthController {
    private final JdbcTemplate jdbc;
    @GetMapping("/api/health/live") public Result<String> live() { return Result.ok("UP"); }
    @GetMapping("/api/health") public Result<String> health() { jdbc.queryForObject("SELECT 1",Integer.class); return Result.ok("UP"); }
}
