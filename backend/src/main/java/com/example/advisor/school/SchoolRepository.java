package com.example.advisor.school;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Repository;

import java.io.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

@Repository
public class SchoolRepository {
    private static final String HEADER = "id,name,deviation,school_category";
    private final Path file;
    private volatile NavigableMap<Integer, Entry> byId;
    private UUID revision = UUID.randomUUID();

    public SchoolRepository(Resource resource) {
        file = null;
        byId = read(resource);
    }

    @Autowired
    public SchoolRepository(@Value("${advisor.school-master:classpath:school-master.csv}") Resource seed,
                            @Value("${advisor.master-directory:${user.home}/.hanasaki-advisor-dev}") String directory)
            throws IOException {
        file = (seed instanceof ClassPathResource ? Path.of(directory, "school-master.csv")
                : seed.getFile().toPath()).toAbsolutePath();
        if (Files.notExists(file)) {
            byId = read(seed);
            persist(byId, false);
        } else {
            byId = read(new FileSystemResource(file));
        }
    }

    private static NavigableMap<Integer, Entry> read(Resource resource) {
        var loaded = new TreeMap<Integer, Entry>();
        try (var reader = new BufferedReader(new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8))) {
            String header = reader.readLine();
            if (header != null) header = header.replace("\uFEFF", "");
            boolean hasStatus = (HEADER + ",is_active").equals(header);
            if (!hasStatus && !HEADER.equals(header)) {
                throw new IllegalArgumentException("Expected id,name,deviation,school_category header");
            }
            String line;
            int lineNumber = 1;
            while ((line = reader.readLine()) != null) {
                lineNumber++;
                if (line.isBlank()) continue;
                try {
                    List<String> cells = cells(line);
                    if (cells.size() != (hasStatus ? 5 : 4)) throw new IllegalArgumentException("Invalid column count");
                    int id = Integer.parseInt(cells.get(0).trim());
                    if (id <= 0) throw new IllegalArgumentException("ID must be positive");
                    String name = cells.get(1);
                    if (name.isBlank() || name.codePointCount(0, name.length()) > 120) {
                        throw new IllegalArgumentException("Name must have 1..120 characters");
                    }
                    // Match the former NUMERIC(4,1) column and its rounding.
                    BigDecimal deviation = new BigDecimal(cells.get(2).trim()).setScale(1, RoundingMode.HALF_UP);
                    if (deviation.abs().compareTo(new BigDecimal("999.9")) > 0) throw new IllegalArgumentException("Deviation out of range");
                    SchoolCategory category = SchoolCategory.valueOf(cells.get(3).trim());
                    boolean active = !hasStatus || switch (cells.get(4)) {
                        case "true" -> true;
                        case "false" -> false;
                        default -> throw new IllegalArgumentException("Invalid is_active");
                    };
                    if (loaded.putIfAbsent(id, new Entry(id, name, deviation.doubleValue(), category, active)) != null) {
                        throw new IllegalArgumentException("Duplicate ID " + id);
                    }
                } catch (IllegalArgumentException ex) {
                    throw new IllegalArgumentException("Line " + lineNumber + ": " + ex.getMessage(), ex);
                }
            }
            if (loaded.isEmpty()) throw new IllegalArgumentException("School master is empty");
        } catch (IOException | IllegalArgumentException ex) {
            throw new IllegalStateException("Cannot load school master " + resource.getDescription() + ": " + ex.getMessage(), ex);
        }
        return Collections.unmodifiableNavigableMap(loaded);
    }

    public record Master(UUID revision, Collection<Entry> schools) {}
    public record Change(UUID revision, String name, BigDecimal deviation, SchoolCategory category, Boolean active) {}

    public synchronized Master list() {
        return new Master(revision, byId.values());
    }

    public synchronized Master save(Integer id, Change change) throws IOException {
        if (!revision.equals(change.revision())) {
            throw new IllegalArgumentException("別の画面で更新されています。一覧を再読み込みしてください。");
        }
        String name = change.name() == null ? "" : change.name().strip();
        if (name.isBlank() || name.codePointCount(0, name.length()) > 120 || name.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("高校名は改行なしの1～120文字で入力してください。");
        }
        if (change.category() == null || change.active() == null) throw new IllegalArgumentException("区分と使用状態が必要です。");
        BigDecimal value = change.deviation();
        if (value == null || value.signum() < 0 || value.compareTo(BigDecimal.valueOf(100)) > 0
                || value.stripTrailingZeros().scale() > 1) {
            throw new IllegalArgumentException("基準偏差値は0～100の範囲で小数第1位まで入力してください。");
        }
        if (id == null) {
            if (byId.lastKey() == Integer.MAX_VALUE) throw new IllegalArgumentException("高校番号の上限です。");
            id = byId.lastKey() + 1;
        } else if (!byId.containsKey(id)) {
            throw new IllegalArgumentException("指定の高校番号は存在しません。");
        }
        var next = new TreeMap<>(byId);
        next.put(id, new Entry(id, name, value.doubleValue(), change.category(), change.active()));
        persist(next, true);
        byId = Collections.unmodifiableNavigableMap(next);
        revision = UUID.randomUUID();
        return list();
    }

    private void persist(Map<Integer, Entry> entries, boolean backup) throws IOException {
        Path directory = Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(directory, "schools-", ".tmp");
        try {
            try (var out = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
                out.write(HEADER + ",is_active\r\n");
                for (Entry e : entries.values()) {
                    out.write(e.id + ",\"" + e.name.replace("\"", "\"\"") + "\"," + e.deviation
                            + "," + e.category + "," + e.active + "\r\n");
                }
            }
            if (backup) {
                Path backups = Files.createDirectories(directory.resolve("backup"));
                Files.copy(file, backups.resolve("school-master-" + System.currentTimeMillis() + "-" + revision + ".csv"));
            }
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    public Optional<School> findSchoolByCode(String code) {
        return Optional.ofNullable(byId.get(id(code, "school-", "School"))).map(Entry::school);
    }
    public Optional<Course> findCourseByCode(String code) {
        return Optional.ofNullable(byId.get(id(code, "course-", "Course"))).map(Entry::course);
    }
    private static int id(String code, String prefix, String label) {
        if (code == null || !code.startsWith(prefix)) throw new IllegalArgumentException(label + " code format is invalid.");
        return Integer.parseInt(code.substring(prefix.length()));
    }
    public record Entry(int id, String name, double deviation, SchoolCategory category, boolean active) {
        School school() { return new School("school-" + id, name, category); }
        Course course() {
            // Keep the existing course interpretation; names already contain the course label.
            return new Course("course-" + id, "school-" + id, "普通科", name, ScoreType.FIVE_SUBJECT, deviation);
        }
    }

    private static List<String> cells(String line) {
        List<String> result = new ArrayList<>();
        int i = 0;
        do {
            StringBuilder value = new StringBuilder();
            if (i < line.length() && line.charAt(i) == '"') {
                i++;
                boolean closed = false;
                while (i < line.length()) {
                    char c = line.charAt(i++);
                    if (c != '"') value.append(c);
                    else if (i < line.length() && line.charAt(i) == '"') { value.append('"'); i++; }
                    else { closed = true; break; }
                }
                if (!closed || (i < line.length() && line.charAt(i) != ',')) throw new IllegalArgumentException("Invalid CSV quoting");
            } else {
                while (i < line.length() && line.charAt(i) != ',') {
                    char c = line.charAt(i++);
                    if (c == '"') throw new IllegalArgumentException("Invalid CSV quoting");
                    value.append(c);
                }
            }
            result.add(value.toString());
            if (i == line.length()) break;
            i++;
            if (i == line.length()) { result.add(""); break; }
        } while (true);
        return result;
    }
}
