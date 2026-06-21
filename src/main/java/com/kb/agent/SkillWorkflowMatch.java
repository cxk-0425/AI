package com.kb.agent;

import java.util.Collections;
import java.util.List;

/**
 * 已沉淀 Skill/SOP 流程的匹配结果。
 */
public record SkillWorkflowMatch(
        boolean matched,
        double confidence,
        String reason,
        List<PlanStep> steps
) {
    public static SkillWorkflowMatch matched(double confidence, String reason, List<PlanStep> steps) {
        return new SkillWorkflowMatch(true, confidence, reason, steps);
    }

    public static SkillWorkflowMatch notMatched(double confidence, String reason) {
        return new SkillWorkflowMatch(false, confidence, reason, Collections.emptyList());
    }

    public boolean hasExecutableSteps() {
        return steps != null && !steps.isEmpty();
    }
}
