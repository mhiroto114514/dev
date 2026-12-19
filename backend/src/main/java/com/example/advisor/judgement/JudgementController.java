package com.example.advisor.judgement;

import com.example.advisor.school.SchoolRepository;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/judgements")
public class JudgementController {

    private final CsvImportService csvImportService;

    private final SchoolRepository schools;

    public JudgementController(CsvImportService csvImportService, SchoolRepository schools) {
        this.schools = schools;
        this.csvImportService = csvImportService;
    }

    @PostMapping("/csv-import")
    public CsvImportResponse csvImport(@RequestParam("file") MultipartFile file) {
        // One master revision for the entire batch, even when another tab edits a school.
        synchronized (schools) {
            return csvImportService.importAndJudge(file);
        }
    }

    @PostMapping("/csv-preview")
    public CsvImportResponse csvPreview(@RequestParam("files") MultipartFile[] files) {
        synchronized (schools) {
            return csvImportService.preview(files);
        }
    }
}
