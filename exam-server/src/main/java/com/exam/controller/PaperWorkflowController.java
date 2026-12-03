package com.exam.controller;
import com.exam.common.Result;
import com.exam.service.FixedPaperImportService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;

@RestController
@RequestMapping("/api/papers")
@RequiredArgsConstructor
public class PaperWorkflowController {
    private final FixedPaperImportService fixed;
    private final com.exam.service.RandomPaperService random;
    @PostMapping("/random-preview") public Result<com.exam.service.RandomPaperService.Plan> plan(@RequestBody com.exam.dto.RandomPaperRequest req){return Result.ok(random.preview(req));}
    @PostMapping("/random") public Result<Long> random(@RequestBody com.exam.dto.RandomPaperRequest req){return Result.ok(random.generate(req));}
    @PostMapping("/import-preview") public Result<FixedPaperImportService.Preview> preview(@RequestParam MultipartFile file){return Result.ok(fixed.preview(file));}
    @PostMapping("/import-confirm") public Result<Long> create(@RequestBody FixedPaperImportService.CreateRequest req){return Result.ok(fixed.create(req));}
    @GetMapping("/import-template/{format}") public void template(@PathVariable String format,HttpServletResponse res) throws IOException {
        boolean word="word".equalsIgnoreCase(format);res.setContentType(word?"application/vnd.openxmlformats-officedocument.wordprocessingml.document":"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");res.setHeader("Content-Disposition","attachment;filename=fixed-paper-template."+(word?"docx":"xlsx"));fixed.template(word?"WORD":"EXCEL",res.getOutputStream());
    }
}
