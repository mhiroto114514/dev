package com.example.advisor.school;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.Map;

@RestController
@RequestMapping("/api/school-master")
public class SchoolMasterController {
    private final SchoolRepository schools;

    public SchoolMasterController(SchoolRepository schools) {
        this.schools = schools;
    }

    @GetMapping
    public SchoolRepository.Master list() {
        return schools.list();
    }

    @PostMapping(consumes = "application/json")
    public SchoolRepository.Master add(@RequestBody SchoolRepository.Change change) throws IOException {
        return schools.save(null, change);
    }

    @PutMapping(value = "/{id}", consumes = "application/json")
    public SchoolRepository.Master update(@PathVariable int id, @RequestBody SchoolRepository.Change change) throws IOException {
        return schools.save(id, change);
    }

    @ExceptionHandler(IOException.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public Map<String, String> failedSave() {
        return Map.of("message", "保存できませんでした。ファイルの使用状況・書き込み権限と空き容量を確認してください。");
    }
}
