package com.example.advisor.school;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ClassPathResource;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

class SchoolMasterTest {
    @TempDir Path directory;

    private SchoolRepository open() throws IOException {
        return new SchoolRepository(new ClassPathResource("school-master.csv"), directory.toString());
    }

    private SchoolRepository.Change change(SchoolRepository schools, boolean active) {
        return new SchoolRepository.Change(schools.list().revision(), "追加校（A, \"特進\"）",
                new BigDecimal("68.5"), SchoolCategory.PRIVATE, active);
    }

    @Test void preservesIdsAndStoppedSchoolsAcrossRestarts() throws Exception {
        var schools = open();
        var original = Files.readString(directory.resolve("school-master.csv"));
        var addition = change(schools, true);
        schools.save(null, addition);
        assertThrows(IllegalArgumentException.class, () -> schools.save(null, addition));
        try (var backups = Files.list(directory.resolve("backup"))) {
            assertEquals(original, Files.readString(backups.findFirst().orElseThrow()));
        }
        schools.save(475, change(schools, false));
        var restarted = open();
        assertFalse(restarted.list().schools().stream().filter(e -> e.id() == 475).findFirst().orElseThrow().active());
        assertEquals(addition.name(), restarted.findSchoolByCode("school-475").orElseThrow().name());
        assertEquals(68.5, restarted.findCourseByCode("course-475").orElseThrow().deviationValue());
        restarted.save(null, change(restarted, true));
        assertTrue(restarted.findSchoolByCode("school-476").isPresent());
        restarted.save(475, change(restarted, true));
        assertTrue(open().list().schools().stream().allMatch(SchoolRepository.Entry::active));
    }

    @Test void failedBackupLeavesDiskAndLiveMasterUnchanged() throws Exception {
        var schools = open();
        var before = schools.list();
        Files.createFile(directory.resolve("backup"));
        assertThrows(IOException.class, () -> schools.save(1, change(schools, false)));
        assertEquals(before.revision(), schools.list().revision());
        assertEquals("大宮（理数）", open().findSchoolByCode("school-1").orElseThrow().name());
    }

    @Test void rejectsInvalidRowsAndDoesNotResetDamagedMaster() throws Exception {
        var schools = open();
        assertThrows(IllegalArgumentException.class, () -> schools.save(0, change(schools, false)));
        for (String name : new String[]{" ", "a\nb", "a".repeat(121)}) {
            assertThrows(IllegalArgumentException.class, () -> schools.save(1, new SchoolRepository.Change(
                    schools.list().revision(), name, BigDecimal.TEN, SchoolCategory.PUBLIC, true)));
        }
        var file = directory.resolve("school-master.csv");
        Files.writeString(file, "id,name,deviation,school_category,is_active\n1,A,70,PUBLIC,invalid\n");
        assertThrows(IllegalStateException.class, this::open);
        assertTrue(Files.readString(file).contains("invalid"));
    }
}
