package com.kb.agent;

import com.kb.agent.rule.RuleBasedValidationResult;

import java.util.List;

/**
 * Supervisor 给 Planner replan 的结构化反馈。
 */
public record ReplanFeedback(
        List<PlanStep> originalSteps,
        List<String> missingSteps,
        List<String> violations,
        List<String> warnings,
        String comment,
        Double ruleScore,
        Double alignScore,
        Double actionCoverage,
        Double keywordOverlap,
        Double supervisorScore
) {
    public static ReplanFeedback fromValidation(List<PlanStep> originalSteps, ValidationResult validation) {
        return new ReplanFeedback(
                originalSteps == null ? List.of() : originalSteps,
                validation == null ? List.of() : validation.missingSteps(),
                List.of(),
                List.of(),
                validation == null ? "" : validation.comment(),
                null,
                null,
                null,
                null,
                null
        );
    }

    public static ReplanFeedback fromRuleResult(List<PlanStep> originalSteps, RuleBasedValidationResult result) {
        return new ReplanFeedback(
                originalSteps == null ? List.of() : originalSteps,
                result == null ? List.of() : result.missingSteps(),
                result == null ? List.of() : result.violations(),
                result == null ? List.of() : result.warnings(),
                result == null ? "" : result.comment(),
                result == null ? null : result.ruleScore(),
                result == null ? null : result.alignScore(),
                result == null ? null : result.actionCoverage(),
                result == null ? null : result.keywordOverlap(),
                result == null ? null : result.supervisorScore()
        );
    }
}
