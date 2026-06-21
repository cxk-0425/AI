package com.kb.agent.rule;

import java.util.List;

/**
 * 规则型 Supervisor 校验结果。
 */
public record RuleBasedValidationResult(
        RuleValidationDecision decision,
        double ruleScore,
        double alignScore,
        double actionCoverage,
        double keywordOverlap,
        double supervisorScore,
        List<String> missingSteps,
        List<String> violations,
        List<String> warnings,
        String comment
) {
    public boolean shouldReplan() {
        return decision == RuleValidationDecision.REPLAN;
    }

    public boolean needsLlmRecheck() {
        return decision == RuleValidationDecision.LLM_RECHECK;
    }

    public boolean passed() {
        return decision == RuleValidationDecision.PASS;
    }
}
