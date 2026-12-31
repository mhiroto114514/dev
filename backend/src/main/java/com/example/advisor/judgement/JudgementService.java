package com.example.advisor.judgement;

import com.example.advisor.school.Course;
import com.example.advisor.school.School;
import com.example.advisor.school.SchoolRepository;
import com.example.advisor.school.ScoreType;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

@Service
public class JudgementService {

    private final SchoolRepository schoolRepository;
    public JudgementService(SchoolRepository schoolRepository) {
        this.schoolRepository = schoolRepository;
    }

    public JudgementResponse judge(JudgementRequest request) {
        JudgementResponse response = evaluate(request, false);
        validateStoredDeviationRange(request);
        return response;
    }

    public JudgementResponse preview(JudgementRequest request) {
        return evaluate(request, true);
    }

    private JudgementResponse evaluate(JudgementRequest request, boolean allowEmptyChoices) {
        List<Integer> ids = SchoolChoices.ids(request.desiredCourseCodes());
        if (!allowEmptyChoices && ids.stream().allMatch(java.util.Objects::isNull)) {
            throw new IllegalArgumentException("志望校を1校以上選択してください。");
        }
        boolean five = request.scienceScore() != null || request.socialstudiesScore() != null
                || request.scienceDeviation() != null || request.socialstudiesDeviation() != null
                || request.fiveSubjectDeviation() != null || request.saitamaDeviationFive() != null;
        ScoreType type = five ? ScoreType.FIVE_SUBJECT : ScoreType.THREE_SUBJECT;
        Double deviation = five ? request.saitamaDeviationFive() : request.saitamaDeviationThree();
        if (deviation == null) {
            throw new IllegalArgumentException(five
                    ? "埼玉5教科偏差値（saitama_deviation_five）が必要です。"
                    : "埼玉3教科偏差値（saitama_deviation_three）が必要です。");
        }
        return new JudgementResponse(ids.stream()
                .map(id -> id == null ? null : buildSchoolResult("course-" + id, type, deviation))
                .toList());
    }

    private SchoolJudgementResult buildSchoolResult(String courseCode, ScoreType type, double studentDeviation) {
        Course desiredCourse = schoolRepository.findCourseByCode(courseCode)
            .orElseThrow(() -> new IllegalArgumentException("志望コースが見つかりません。"));
        School desiredSchool = schoolRepository.findSchoolByCode(desiredCourse.schoolCode())
            .orElseThrow();

        // Subtract in decimal so e.g. 65.1 - 62.1 reaches the inclusive A boundary.
        BigDecimal difference = BigDecimal.valueOf(studentDeviation)
                .subtract(BigDecimal.valueOf(desiredCourse.deviationValue()));

        return new SchoolJudgementResult(
            desiredSchool.name(),
            desiredCourse.department(),
            desiredCourse.courseName(),
            "",
            desiredSchool.schoolCategory(),
            toJudgement(difference),
            type,
            studentDeviation,
            desiredCourse.deviationValue(),
            difference.doubleValue()
        );
    }

    // The import endpoint previously rejected numeric overflow when INSERT ran.
    private void validateStoredDeviationRange(JudgementRequest request) {
        Double[] values = {request.japaneseDeviation(), request.mathDeviation(), request.englishDeviation(),
                request.scienceDeviation(), request.socialstudiesDeviation(), request.threeSubjectDeviation(),
                request.fiveSubjectDeviation(), request.saitamaDeviationThree(), request.saitamaDeviationFive()};
        for (Double value : values) {
            if (value != null && (!Double.isFinite(value) || BigDecimal.valueOf(value)
                    .setScale(1, RoundingMode.HALF_UP).abs().compareTo(new BigDecimal("999.9")) > 0)) {
                throw new IllegalArgumentException("偏差値が扱える範囲（-999.9〜999.9）を超えています。");
            }
        }
    }

    private String toJudgement(BigDecimal difference) {
        if (difference.compareTo(BigDecimal.valueOf(3)) >= 0) {
            return "A";
        }
        if (difference.compareTo(BigDecimal.valueOf(-2)) >= 0) {
            return "B";
        }
        if (difference.compareTo(BigDecimal.valueOf(-5)) >= 0) {
            return "C";
        }
        return "D";
    }
}
