package com.exam.controller;

import com.exam.common.*;
import com.exam.service.*;
import com.exam.security.SecurityUtils;
import com.exam.util.QuestionExtras;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.ResponseEntity;
import java.util.*;

@RestController @RequiredArgsConstructor
public class QuestionMediaController {
    private final QuestionMediaService media;
    private final QuestionService questions;
    private final StudentExamService students;
    private final MarkingService marking;
    @PostMapping("/api/question-media")
    public Result<Map<String,Object>> upload(@RequestParam MultipartFile file) {return Result.ok(media.upload(file));}
    @GetMapping("/api/question-media/{id}")
    public ResponseEntity<byte[]> teacher(@PathVariable String id,@RequestParam(required=false) Long questionId,@RequestParam(required=false) Long recordId) {
        if(SecurityUtils.isAdmin() || media.own(id))return media.read(id);
        if(questionId!=null) {
            QuestionService.QuestionVO q=questions.detail(questionId);
            if(q.getContentImageIds().contains(id) || q.getAnalysisImageIds().contains(id) || q.getOptions().stream().anyMatch(o->o.getImageIds().contains(id)))return media.read(id);
        }
        if(recordId!=null) {
            for(com.exam.entity.ExamAnswer a:marking.detail(recordId).getAnswers()) {
                if(QuestionMediaService.contains(a.getContentImageIdsSnapshot(),id) || QuestionMediaService.contains(a.getAnalysisImageIdsSnapshot(),id))return media.read(id);
                try {for(Map<String,Object> o:new com.fasterxml.jackson.databind.ObjectMapper().readValue(a.getOptionsSnapshot()==null?"[]":a.getOptionsSnapshot(),new com.fasterxml.jackson.core.type.TypeReference<List<Map<String,Object>>>(){}))if(o.get("imageIds") instanceof List && ((List<?>)o.get("imageIds")).contains(id))return media.read(id);}
                catch(java.io.IOException e){throw new IllegalStateException(e);}
            }
        }
        throw new BizException(404,"图片不存在或无权查看");
    }
    @GetMapping("/api/student/records/{recordId}/media/{id}")
    public ResponseEntity<byte[]> student(@PathVariable Long recordId,@PathVariable String id) {students.requireMedia(recordId,id);return media.read(id);}
}
