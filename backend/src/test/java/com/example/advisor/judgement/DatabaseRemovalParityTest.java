package com.example.advisor.judgement;

import com.example.advisor.school.SchoolRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.util.Map;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class DatabaseRemovalParityTest {
    @Test void matchesFrozenResponsesExceptForExplicitSaitamaRuleChanges() throws Exception {
        var schools = new SchoolRepository(new ClassPathResource("school-master.csv"));
        var csv = new CsvImportService(new JudgementService(schools));
        var baseline = new ObjectMapper().readTree(new ClassPathResource("db-removal-baseline.json").getInputStream());
        Map<String, String> actual = DatabaseRemovalCases.capture(csv, schools);
        assertEquals(baseline.get("cases").size(), actual.size());
        for (var entry : actual.entrySet()) {
            String name = entry.getKey();
            if (!baseline.get("cases").has(name)) fail(name);
            var response = new ObjectMapper().readTree(Path.of("target", "db-removal-responses", name + ".json").toFile());
            switch (name) {
                case "average-fallback-import", "average-fallback-preview",
                     "five-fallback-import", "five-fallback-preview",
                     "old-three-choice-columns-import", "old-three-choice-columns-preview" -> {
                    assertEquals(400, response.path("status").asInt(), name);
                    String column = name.startsWith("old-three") ? "saitama_deviation_three" : "saitama_deviation_five";
                    assertTrue(response.path("message").asText().contains(column), name);
                }
                case "three-only-import", "three-only-preview", "multiple-sorted-deduplicated",
                     "round-zero-import", "round-eight-import" -> {
                    assertEquals(200, response.path("status").asInt());
                    var rows = response.at("/body/ledgers");
                    assertEquals(name.startsWith("multiple") ? 2 : 1, rows.size());
                    for (int i = 0; i < rows.size(); i++) {
                        int round = switch (name) {
                            case "round-zero-import" -> 0;
                            case "round-eight-import" -> 8;
                            default -> i + 1;
                        };
                        assertEquals(round, rows.get(i).required("times").asInt());
                        var choice = rows.get(i).at("/results/0");
                        assertEquals("THREE_SUBJECT", choice.path("usedScoreType").asText());
                        assertEquals(65.1, choice.path("studentDeviationValue").asDouble());
                        assertEquals("D", choice.path("judgement").asText());
                    }
                }
                default -> assertEquals(baseline.get("cases").get(name).asText(), entry.getValue(), name);
            }
        }
    }
}
