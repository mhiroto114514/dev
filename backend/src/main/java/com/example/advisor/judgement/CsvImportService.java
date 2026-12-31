package com.example.advisor.judgement;

import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class CsvImportService {

    private final JudgementService judgementService;

    public CsvImportService(JudgementService judgementService) {
        this.judgementService = judgementService;
    }

    public CsvImportResponse importAndJudge(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Please select a CSV file.");
        }

        List<StudentLedgerResult> ledgers = new ArrayList<>();

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
            String headerLine = reader.readLine();
            if (headerLine == null || headerLine.isBlank()) {
                throw new IllegalArgumentException("CSV header is missing.");
            }

            Map<String, Integer> headerIndex = toHeaderIndex(headerLine);
            int lineNumber = 1;
            String line;
            while ((line = reader.readLine()) != null) {
                lineNumber++;
                if (line.isBlank()) {
                    continue;
                }
                try {
                    JudgementRequest request = parseLine(line, lineNumber, headerIndex);
                    ledgers.add(toLedger(request, judgementService.judge(request)));
                } catch (IllegalArgumentException ex) {
                    throw new IllegalArgumentException(file.getOriginalFilename() + " / " + lineNumber + "行目: " + ex.getMessage(), ex);
                }
            }
        } catch (IOException ex) {
            throw new IllegalArgumentException("Failed to read CSV file.");
        }

        if (ledgers.isEmpty()) {
            throw new IllegalArgumentException("No data rows were found in CSV.");
        }

        return new CsvImportResponse(ledgers);
    }

    private JudgementRequest parseLine(String line, int lineNumber, Map<String, Integer> headerIndex) {
        String[] cells = line.split(",", -1);
        String studentName = getRequiredCell(cells, headerIndex, lineNumber, "name");
        int studentCode = parseInt(getRequiredCell(cells, headerIndex, lineNumber, "student_id"), lineNumber, "student_id");
        int times = parseInt(getRequiredCell(cells, headerIndex, lineNumber, "times"), lineNumber, "times");
        int japanese = parseInt(getRequiredCell(cells, headerIndex, lineNumber, "japanese"), lineNumber, "japanese");
        int math = parseInt(getRequiredCell(cells, headerIndex, lineNumber, "math"), lineNumber, "math");
        int english = parseInt(getRequiredCell(cells, headerIndex, lineNumber, "english"), lineNumber, "english");

        Integer science = parseNullableInt(
                getOptionalCellIfPresent(cells, headerIndex, "science"),
                lineNumber,
                "science"
        );
        Integer socialstudies = parseNullableInt(
                getOptionalCellIfPresent(cells, headerIndex, "socialstudies", "socialscience"),
                lineNumber,
                "socialstudies"
        );

        double deviationJapanese = parseDeviation(
                getRequiredCell(cells, headerIndex, lineNumber, "deviation_japanese"),
                lineNumber,
                "deviation_japanese"
        );
        double deviationMath = parseDeviation(
                getRequiredCell(cells, headerIndex, lineNumber, "deviation_math"),
                lineNumber,
                "deviation_math"
        );
        double deviationEnglish = parseDeviation(
                getRequiredCell(cells, headerIndex, lineNumber, "deviation_english"),
                lineNumber,
                "deviation_english"
        );
        Double deviationScience = parseNullableDeviation(
                getOptionalCellIfPresent(cells, headerIndex, "deviation_science"),
                lineNumber,
                "deviation_science"
        );
        Double deviationSocialstudies = parseNullableDeviation(
                getOptionalCellIfPresent(cells, headerIndex, "deviation_socialstudies", "deviation_socialscience"),
                lineNumber,
                "deviation_socialstudies"
        );
        double deviationThree = parseDeviation(
                getRequiredCell(cells, headerIndex, lineNumber, "deviation_three"),
                lineNumber,
                "deviation_three"
        );
        Double deviationFive = parseNullableDeviation(
                getOptionalCellIfPresent(cells, headerIndex, "deviation_five"),
                lineNumber,
                "deviation_five"
        );
        Double saitamaDeviationThree = parseNullableDeviation(
                getOptionalCellIfPresent(cells, headerIndex, "saitama_deviation_three"),
                lineNumber,
                "saitama_deviation_three"
        );
        Double saitamaDeviationFive = parseNullableDeviation(
                getOptionalCellIfPresent(cells, headerIndex, "saitama_deviation_five"),
                lineNumber,
                "saitama_deviation_five"
        );

        List<String> desiredCourseCodes = new ArrayList<>();
        for (int i = 0; i < SchoolChoices.COLUMNS.size(); i++) {
            String column = SchoolChoices.COLUMNS.get(i);
            String raw = i < 3 ? getOptionalCell(cells, headerIndex, column)
                    : getOptionalCellIfPresent(cells, headerIndex, column);
            desiredCourseCodes.add(raw == null || raw.isBlank() ? null : "course-" + parseInt(raw, lineNumber, column));
        }
        SchoolChoices.ids(desiredCourseCodes);

        return new JudgementRequest(
                studentCode,
                studentName,
                times,
                japanese,
                math,
                english,
                science,
                socialstudies,
                deviationJapanese,
                deviationMath,
                deviationEnglish,
                deviationScience,
                deviationSocialstudies,
                deviationThree,
                deviationFive,
                saitamaDeviationThree,
                saitamaDeviationFive,
                desiredCourseCodes
        );

    }

    private StudentLedgerResult toLedger(JudgementRequest r, JudgementResponse response) {
        return new StudentLedgerResult(
                r.studentCode(), r.studentName(), r.times(),
                r.japaneseScore(), r.mathScore(), r.englishScore(), r.scienceScore(), r.socialstudiesScore(),
                r.japaneseDeviation(), r.mathDeviation(), r.englishDeviation(), r.scienceDeviation(), r.socialstudiesDeviation(),
                r.threeSubjectDeviation(), r.fiveSubjectDeviation(), r.saitamaDeviationThree(), r.saitamaDeviationFive(),
                response.results()
        );
    }

    public CsvImportResponse preview(MultipartFile[] files) {
        if (files == null || files.length == 0) throw new IllegalArgumentException("CSVを選択してください。");
        Map<String, JudgementRequest> requests = new HashMap<>();
        Map<String, String> sources = new HashMap<>();
        Map<Integer, String> names = new HashMap<>();
        List<StudentLedgerResult> ledgers = new ArrayList<>();
        for (MultipartFile file : files) {
            String filename = file.getOriginalFilename();
            int lineNumber = 1;
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
                String header = reader.readLine();
                if (header == null || header.isBlank()) throw new IllegalArgumentException("ヘッダーがありません。");
                Map<String, Integer> index = toHeaderIndex(header);
                String line;
                int rows = 0;
                while ((line = reader.readLine()) != null) {
                    lineNumber++;
                    if (line.isBlank()) continue;
                    rows++;
                    JudgementRequest r = parseLine(line, lineNumber, index);
                    if (r.times() < 1 || r.times() > 7) throw new IllegalArgumentException("回数は1〜7で指定してください。");
                    String key = r.studentCode() + ":" + r.times();
                    String source = filename + " / " + lineNumber + "行目";
                    String oldName = names.putIfAbsent(r.studentCode(), r.studentName());
                    if (oldName != null && !oldName.equals(r.studentName())) throw new IllegalArgumentException("生徒コード " + r.studentCode() + " の氏名が一致しません（" + oldName + "）。");
                    JudgementRequest old = requests.putIfAbsent(key, r);
                    if (old != null) {
                        if (!old.equals(r)) throw new IllegalArgumentException("同じ生徒・回の内容が " + sources.get(key) + " と異なります。");
                        continue;
                    }
                    sources.put(key, source);
                    ledgers.add(toLedger(r, judgementService.preview(r)));
                }
                if (rows == 0) throw new IllegalArgumentException("データ行がありません。");
            } catch (IOException | IllegalArgumentException ex) {
                throw new IllegalArgumentException(filename + " / " + lineNumber + "行目: " + ex.getMessage(), ex);
            }
        }
        ledgers.sort(java.util.Comparator.comparing(StudentLedgerResult::studentCode).thenComparing(StudentLedgerResult::times));
        return new CsvImportResponse(ledgers);
    }

    private Map<String, Integer> toHeaderIndex(String headerLine) {
        String[] headers = headerLine.split(",", -1);
        Map<String, Integer> index = new HashMap<>();
        for (int i = 0; i < headers.length; i++) {
            String key = headers[i].replace("\uFEFF", "").trim().toLowerCase();
            index.put(key, i);
        }
        return index;
    }

    private String getRequiredCell(String[] cells, Map<String, Integer> headerIndex, int lineNumber, String... names) {
        String value = getOptionalCell(cells, headerIndex, names);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("CSV line " + lineNumber + ": " + names[0] + " is required.");
        }
        return value;
    }

    private String getOptionalCell(String[] cells, Map<String, Integer> headerIndex, String... names) {
        Integer idx = resolveHeaderIndex(headerIndex, names);
        if (idx == null) {
            throw new IllegalArgumentException("CSV header is missing column: " + names[0]);
        }
        if (idx >= cells.length) {
            return "";
        }
        return cells[idx].trim();
    }

    private String getOptionalCellIfPresent(String[] cells, Map<String, Integer> headerIndex, String... names) {
        Integer idx = resolveHeaderIndex(headerIndex, names);
        if (idx == null || idx >= cells.length) {
            return null;
        }
        String value = cells[idx].trim();
        return value.isBlank() ? null : value;
    }

    private Integer resolveHeaderIndex(Map<String, Integer> headerIndex, String... names) {
        for (String name : names) {
            Integer candidate = headerIndex.get(name.toLowerCase());
            if (candidate != null) {
                return candidate;
            }
        }
        return null;
    }

    private int parseInt(String raw, int lineNumber, String column) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("CSV line " + lineNumber + ": invalid integer in " + column);
        }
    }

    private double parseDeviation(String raw, int lineNumber, String column) {
        try {
            double value = Double.parseDouble(raw.trim());
            if (!Double.isFinite(value)) throw new NumberFormatException();
            return roundToOneDecimal(value);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("CSV line " + lineNumber + ": invalid number in " + column);
        }
    }

    private Integer parseNullableInt(String raw, int lineNumber, String column) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return parseInt(raw, lineNumber, column);
    }

    private Double parseNullableDeviation(String raw, int lineNumber, String column) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return parseDeviation(raw, lineNumber, column);
    }

    private double roundToOneDecimal(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

}
