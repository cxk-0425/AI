package com.kb.unit.rule;

import com.kb.agent.PlanStep;
import com.kb.agent.rule.ConfigActionInferencer;
import com.kb.agent.rule.RuleBasedPlanValidator;
import com.kb.agent.rule.RuleBasedValidationResult;
import com.kb.agent.rule.RuleValidationDecision;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("unit")
@DisplayName("RuleBasedPlanValidator 单元测试")
class RuleBasedPlanValidatorTest {

    private final RuleBasedPlanValidator validator =
            new RuleBasedPlanValidator(new ConfigActionInferencer());

    @Test
    @DisplayName("动作和关键词完全覆盖时应直接通过")
    void validate_fullCoverage_shouldPass() {
        List<PlanStep> steps = List.of(
                new PlanStep(1, "createActivity", "创建满减活动", Map.of("activityType", "FULL_REDUCTION"), List.of()),
                new PlanStep(2, "configureActivityRules", "配置满100减20规则",
                        Map.of("threshold", 100, "discount", 20), List.of(1)),
                new PlanStep(3, "toggleActivityStatus", "上线活动", Map.of("enabled", true), List.of(1, 2))
        );

        RuleBasedValidationResult result = validator.validate("创建满减活动，满100减20，并上线", steps);

        assertThat(result.decision()).isEqualTo(RuleValidationDecision.PASS);
        assertThat(result.actionCoverage()).isEqualTo(1.0);
        assertThat(result.keywordOverlap()).isGreaterThanOrEqualTo(0.85);
    }

    @Test
    @DisplayName("动作明显缺失时应直接要求重规划")
    void validate_missingRequiredAction_shouldReplan() {
        List<PlanStep> steps = List.of(
                new PlanStep(1, "createActivity", "创建满减活动", Map.of(), List.of())
        );

        RuleBasedValidationResult result = validator.validate("创建满减活动，满100减20，并上线", steps);

        assertThat(result.decision()).isEqualTo(RuleValidationDecision.REPLAN);
        assertThat(result.missingSteps())
                .anySatisfy(message -> assertThat(message).contains("configureActivityRules"))
                .anySatisfy(message -> assertThat(message).contains("toggleActivityStatus"));
    }

    @Test
    @DisplayName("对齐分处于灰区时应进入 LLM 复核")
    void validate_middleAlignment_shouldUseLlmRecheck() {
        List<PlanStep> steps = List.of(
                new PlanStep(1, "createActivity", "创建满减活动", Map.of("activityType", "FULL_REDUCTION"), List.of()),
                new PlanStep(2, "configureActivityRules", "配置促销规则",
                        Map.of("threshold", 100, "discount", 20), List.of(1))
        );

        RuleBasedValidationResult result = validator.validate("创建满减活动，满100减20，并上线", steps);

        assertThat(result.decision()).isEqualTo(RuleValidationDecision.LLM_RECHECK);
        assertThat(result.alignScore()).isBetween(0.60, 0.85);
    }

    @Test
    @DisplayName("规则安全分过低时应直接要求重规划")
    void validate_invalidDiscountRule_shouldReplan() {
        List<PlanStep> steps = List.of(
                new PlanStep(1, "createActivity", "创建满减活动", Map.of("activityType", "FULL_REDUCTION"), List.of()),
                new PlanStep(2, "configureActivityRules", "配置满100减120规则",
                        Map.of("threshold", 100, "discount", 120), List.of(1))
        );

        RuleBasedValidationResult result = validator.validate("创建满减活动，满100减120", steps);

        assertThat(result.decision()).isEqualTo(RuleValidationDecision.REPLAN);
        assertThat(result.violations()).anySatisfy(message -> assertThat(message).contains("小于门槛"));
    }
}
