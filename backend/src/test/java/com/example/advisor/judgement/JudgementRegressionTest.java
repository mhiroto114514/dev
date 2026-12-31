package com.example.advisor.judgement;

import com.example.advisor.school.SchoolCategory;
import com.example.advisor.school.SchoolRepository;
import com.example.advisor.school.ScoreType;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class JudgementRegressionTest {
    private static final List<String> CHOICES = List.of("course-1", "course-2", "course-3", "course-4", "course-5");
    private static final SchoolCategory[] CATEGORIES = {
            SchoolCategory.PUBLIC, SchoolCategory.PRIVATE, SchoolCategory.NATIONAL, SchoolCategory.KOSEN
    };

    // Tenths keep test inputs independent of the production decimal subtraction.
    private static JudgementService service(int target, int rotation) {
        var master = new StringBuilder("id,name,deviation,school_category\n");
        for (int slot = 0; slot < CHOICES.size(); slot++) {
            master.append(slot + 1).append(",School").append(slot + 1).append(',')
                    .append(target / 10.0).append(',').append(CATEGORIES[(slot + rotation) % 4]).append('\n');
        }
        return new JudgementService(new SchoolRepository(
                new ByteArrayResource(master.toString().getBytes(StandardCharsets.UTF_8))));
    }

    private static JudgementRequest request(ScoreType type, double student, List<String> choices) {
        boolean five = type == ScoreType.FIVE_SUBJECT;
        return new JudgementRequest(12345, "Student", 1, 70, 71, 72, five ? 73 : null, five ? 74 : null,
                41.0, 42.0, 43.0, five ? 44.0 : null, five ? 45.0 : null,
                55.0, five ? 56.0 : null, five ? 77.0 : student, five ? student : null, choices);
    }

    @ParameterizedTest
    @EnumSource(ScoreType.class)
    void everyDecimalTargetHonorsAllBoundariesAcrossRanksAndCategories(ScoreType type) {
        int[] gaps = {-51, -50, -49, -21, -20, -19, 29, 30, 31};
        String[] grades = {"D", "C", "C", "C", "B", "B", "B", "A", "A"};
        for (int target = 300; target <= 800; target++) {
            for (int rotation = 0; rotation < CATEGORIES.length; rotation++) {
                var service = service(target, rotation);
                for (int i = 0; i < gaps.length; i++) {
                    double student = (target + gaps[i]) / 10.0;
                    var input = request(type, student, CHOICES);
                    var single = service.judge(input);
                    String context = type + " target=" + target / 10.0 + " student=" + student;
                    assertEquals(single, service.preview(input), context);
                    assertEquals(5, single.results().size(), context);
                    for (int slot = 0; slot < 5; slot++) {
                        var result = single.results().get(slot);
                        assertEquals("School" + (slot + 1), result.schoolName(), context);
                        assertEquals(CATEGORIES[(slot + rotation) % 4], result.schoolCategory(), context);
                        assertEquals(type, result.usedScoreType(), context);
                        assertEquals(student, result.studentDeviationValue(), context);
                        assertEquals(target / 10.0, result.targetDeviationValue(), context);
                        assertEquals(gaps[i] / 10.0, result.difference(), context);
                        assertEquals(grades[i], result.judgement(), context);
                    }
                }
            }
        }
    }

    @ParameterizedTest
    @EnumSource(ScoreType.class)
    void increasingStudentDeviationNeverWorsensGrade(ScoreType type) {
        var choice = List.of("course-1");
        for (int target = 300; target <= 800; target++) {
            var service = service(target, 0);
            int previous = 0;
            for (int student = 300; student <= 800; student++) {
                var result = service.judge(request(type, student / 10.0, choice)).results().get(0);
                int rank = List.of("D", "C", "B", "A").indexOf(result.judgement());
                if (rank < previous) fail(type + " target=" + target / 10.0 + " student=" + student / 10.0);
                previous = rank;
            }
        }
    }

    @ParameterizedTest
    @CsvSource({
            "50,60,,,60,THREE_SUBJECT,B",
            "70,45,,,45,THREE_SUBJECT,D",
            "50,60,55,65,65,FIVE_SUBJECT,A",
            "70,80,60,40,40,FIVE_SUBJECT,D",
            "50,,55,0,0,FIVE_SUBJECT,D",
            "50,0,,,0,THREE_SUBJECT,D",
            "50,,,,,THREE_SUBJECT,ERROR",
            "50,60,55,,,FIVE_SUBJECT,ERROR"
    })
    void onlyMatchingSaitamaValueCanDetermineGrade(int generalThree, Integer three, Integer generalFive,
                                                   Integer five, Integer expected, ScoreType type, String grade) {
        var csv = new CsvImportService(service(600, 0));
        boolean fiveSubjects = type == ScoreType.FIVE_SUBJECT;
        for (int low : List.of(20, 70)) {
            String header = "name,student_id,times,japanese,math,english,deviation_japanese,deviation_math,"
                    + "deviation_english,deviation_science,deviation_socialstudies,deviation_three,"
                    + "saitama_deviation_three,deviation_five,saitama_deviation_five,first_choice,second_choice,third_choice";
            String row = "Student,12345,1,70,71,72," + low + "," + (low + 10) + "," + (low + 20) + ","
                    + (fiveSubjects ? low + "," + (low + 10) : ",") + "," + generalThree + ","
                    + (three == null ? "" : three) + "," + (generalFive == null ? "" : generalFive) + ","
                    + (five == null ? "" : five) + ",1,,";
            var file = new MockMultipartFile("file", "scores.csv", "text/csv",
                    (header + "\n" + row).getBytes(StandardCharsets.UTF_8));
            var files = new MultipartFile[]{file};
            if (expected == null) {
                String column = fiveSubjects ? "saitama_deviation_five" : "saitama_deviation_three";
                for (var error : List.of(assertThrows(IllegalArgumentException.class, () -> csv.importAndJudge(file)),
                        assertThrows(IllegalArgumentException.class, () -> csv.preview(files)))) {
                    assertTrue(error.getMessage().contains("scores.csv / 2行目"));
                    assertTrue(error.getMessage().contains(column));
                }
            } else {
                var single = csv.importAndJudge(file);
                assertEquals(single, csv.preview(files));
                var result = single.ledgers().get(0).results().get(0);
                assertEquals(type, result.usedScoreType());
                assertEquals(expected.doubleValue(), result.studentDeviationValue());
                assertEquals(grade, result.judgement());
            }
        }
    }
}
