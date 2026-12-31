package com.example.advisor.judgement;

import com.example.advisor.school.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CsvPreviewTest {
    private SchoolRepository schools;
    private CsvImportService csv;
    private static final String HEADER = "name,student_id,times,japanese,math,english,deviation_japanese,deviation_math,deviation_english,deviation_three,saitama_deviation_three,first_choice,second_choice,third_choice\n";

    @BeforeEach void setup() {
        schools = mock(SchoolRepository.class);
        Course course = new Course("course-1", "school-1", "", "School", 50);
        School school = new School("school-1", "School", SchoolCategory.PUBLIC);
        when(schools.findCourseByCode("course-1")).thenReturn(Optional.of(course));
        when(schools.findSchoolByCode("school-1")).thenReturn(Optional.of(school));
        csv = new CsvImportService(new JudgementService(schools));
    }

    private MockMultipartFile file(String name, String rows) {
        return new MockMultipartFile("files", name, "text/csv", (HEADER + rows).getBytes(StandardCharsets.UTF_8));
    }

    @ParameterizedTest
    @CsvSource({
            "65.0, 62.1,  2.9, B",
            "65.1, 62.1,  3.0, A",
            "65.2, 62.1,  3.1, A",
            "62.3, 64.4, -2.1, C",
            "62.4, 64.4, -2.0, B",
            "62.5, 64.4, -1.9, B",
            "59.3, 64.4, -5.1, D",
            "59.4, 64.4, -5.0, C",
            "59.5, 64.4, -4.9, C"
    })
    void decimalTargetsRespectInclusiveBoundariesInBothReports(double student, double target,
                                                               double difference, String expected) {
        when(schools.findCourseByCode("course-1")).thenReturn(Optional.of(
                new Course("course-1", "school-1", "", "School", target)));
        String header = HEADER.trim() + ",saitama_deviation_five\n";
        String rows = "Three,1,1,50,50,50,50,50,50,50," + student + ",1,,,\n"
                + "Five,2,1,50,50,50,50,50,50,50,50,1,,," + student + "\n";
        var input = new MockMultipartFile("file", "boundary.csv", "text/csv",
                (header + rows).getBytes(StandardCharsets.UTF_8));
        var single = csv.importAndJudge(input);
        assertEquals(single, csv.preview(new MultipartFile[]{input}));
        assertEquals(2, single.ledgers().size());
        for (var ledger : single.ledgers()) {
            var result = ledger.results().get(0);
            assertEquals(expected, result.judgement());
            assertEquals(difference, result.difference());
        }
    }

    private void fiveSchools() {
        for (int i = 2; i <= 5; i++) {
            var course = new Course("course-" + i, "school-" + i, "", "School " + i, 50);
            var school = new School("school-" + i, "School " + i, SchoolCategory.PRIVATE);
            when(schools.findCourseByCode("course-" + i)).thenReturn(Optional.of(course));
            when(schools.findSchoolByCode("school-" + i)).thenReturn(Optional.of(school));
        }
    }

    private MockMultipartFile fiveFile(String choices) {
        return new MockMultipartFile("files", "five.csv", "text/csv", (HEADER.trim() + ",fourth_choice,fifth_choice\n"
                + "Student,1,1,50,50,50,50.1,50,50,50,58," + choices + "\n").getBytes(StandardCharsets.UTF_8));
    }

    @Test void fiveChoicesWorkInBothModesAndOldCsvPadsToFive() {
        fiveSchools();
        var input = fiveFile("1,2,3,4,5");
        var preview = csv.preview(new MultipartFile[]{input}).ledgers().get(0);
        assertEquals(5, preview.results().size());
        assertEquals("School 5", preview.results().get(4).schoolName());
        assertEquals(preview, csv.importAndJudge(input).ledgers().get(0));
        var old = csv.preview(new MultipartFile[]{file("old.csv", "Student,1,1,50,50,50,50,50,50,50,58,1,,\n")}).ledgers().get(0);
        assertEquals(5, old.results().size());
        assertNull(old.results().get(4));
    }

    @Test void holesAreRetainedAndDuplicatesFail() {
        fiveSchools();
        var imported = csv.importAndJudge(fiveFile("1,,3,,5")).ledgers().get(0);
        assertNull(imported.results().get(1));
        assertEquals("School 5", imported.results().get(4).schoolName());
        var ex = assertThrows(IllegalArgumentException.class, () -> csv.importAndJudge(fiveFile("1,2,3,4,1")));
        assertTrue(ex.getMessage().contains("five.csv / 2行目"));
        assertTrue(ex.getMessage().contains("重複"));
        assertThrows(IllegalArgumentException.class, () -> csv.preview(new MultipartFile[]{fiveFile("1,2,3,4,1")}));
    }

    @Test void choiceValidationRejectsOversizeAndCanonicalDuplicates() {
        assertThrows(IllegalArgumentException.class, () -> SchoolChoices.ids(java.util.List.of("course-1", "course-2", "course-3", "course-4", "course-5", "course-6")));
        assertThrows(IllegalArgumentException.class, () -> SchoolChoices.ids(java.util.List.of("course-1", "course-01")));
        assertThrows(IllegalArgumentException.class, () -> SchoolChoices.ids(java.util.List.of("course-0")));
    }

    @Test void groupsSortsDeduplicatesAndPreservesSlots() {
        String second = "Student,2,2,0,50,50,50.1,50,50,50,58,,1,\n";
        var result = csv.preview(new MultipartFile[]{file("second.csv", second), file("first.csv",
                "Student,2,1,50,50,50,50,50,50,50,58,1,,\nOther,1,1,50,50,50,50,50,50,50,58,1,,\n"), file("copy.csv", second)});
        assertEquals(3, result.ledgers().size());
        assertEquals(1, result.ledgers().get(0).studentCode());
        assertEquals(1, result.ledgers().get(1).times());
        var row = result.ledgers().get(2);
        assertEquals(0, row.japaneseScore());
        assertEquals(50.1, row.japaneseDeviation());
        assertNull(row.scienceScore());
        assertNull(row.results().get(0));
        assertNotNull(row.results().get(1));
        assertNull(row.results().get(2));
    }

    @Test void conflictsIdentifyBothSources() {
        var ex = assertThrows(IllegalArgumentException.class, () -> csv.preview(new MultipartFile[]{
                file("a.csv", "Student,1,1,50,50,50,50,50,50,50,58,1,,\n"),
                file("b.csv", "Student,1,1,51,50,50,50,50,50,50,58,1,,\n")}));
        assertTrue(ex.getMessage().contains("a.csv / 2"));
        assertTrue(ex.getMessage().contains("b.csv / 2"));
    }

    @Test void rejectsInvalidRoundNameAndSchool() {
        assertThrows(IllegalArgumentException.class, () -> csv.preview(new MultipartFile[]{file("range.csv", "Student,1,8,50,50,50,50,50,50,50,58,1,,\n")}));
        assertThrows(IllegalArgumentException.class, () -> csv.preview(new MultipartFile[]{file("name.csv", "Student,1,1,50,50,50,50,50,50,50,58,1,,\nOther,1,2,50,50,50,50,50,50,50,58,1,,\n")}));
        assertThrows(IllegalArgumentException.class, () -> csv.preview(new MultipartFile[]{file("school.csv", "Student,1,1,50,50,50,50,50,50,50,58,99,,\n")}));
    }

    @Test void emptyFilesFailAndNoChoicesAreAllowedForHistory() {
        assertThrows(IllegalArgumentException.class, () -> csv.preview(new MultipartFile[0]));
        assertThrows(IllegalArgumentException.class, () -> csv.preview(new MultipartFile[]{file("empty.csv", "")}));
        var row = csv.preview(new MultipartFile[]{file("none.csv", "Student,1,1,50,50,50,50,50,50,50,58,,,\n")}).ledgers().get(0);
        assertTrue(row.results().stream().allMatch(java.util.Objects::isNull));
    }

    @Test void matchingSaitamaColumnIsMandatoryEvenWithGeneralValuesAndZeroScores() {
        for (String field : new String[]{"", "science", "socialstudies", "deviation_science",
                "deviation_socialstudies", "deviation_five"}) {
            String header = HEADER.trim() + (field.isEmpty() ? "" : "," + field);
            String row = "Student,1,1,50,50,50,50,50,50,60," + (field.isEmpty() ? "" : "70") + ",1,,"
                    + (field.isEmpty() ? "" : ",0");
            var input = new MockMultipartFile("file", "sample.csv", "text/csv",
                    (header + "\n" + row).getBytes(StandardCharsets.UTF_8));
            for (var failure : java.util.List.of(
                    assertThrows(IllegalArgumentException.class, () -> csv.importAndJudge(input)),
                    assertThrows(IllegalArgumentException.class, () -> csv.preview(new MultipartFile[]{input})))) {
                assertTrue(failure.getMessage().contains("sample.csv / 2行目"));
                assertTrue(failure.getMessage().contains(field.isEmpty() ? "saitama_deviation_three" : "saitama_deviation_five"));
            }
        }
    }

    @Test void originalImportMatchesPreview() {
        var input = file("a.csv", "Student,1,1,50,50,50,50,50,50,50,58,1,,\n");
        var preview = csv.preview(new MultipartFile[]{input}).ledgers().get(0);
        var imported = csv.importAndJudge(input).ledgers().get(0);
        assertEquals(preview.results().get(0), imported.results().get(0));
    }
}
