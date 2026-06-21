package com.kb.agent.rule;

import com.kb.agent.PlanStep;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 规则型 Supervisor：先做确定性规则和动作对齐评分，再决定是否需要 LLM 兜底。
 */
@Slf4j
@Service
public class RuleBasedPlanValidator {

    private final ConfigActionInferencer actionInferencer;
    private final ToolSetResolver toolSetResolver;

    @Value("${agent.supervisor.rule-block-threshold:0.70}")
    private double ruleBlockThreshold = 0.70;

    @Value("${agent.supervisor.align-replan-threshold:0.60}")
    private double alignReplanThreshold = 0.60;

    @Value("${agent.supervisor.align-llm-threshold:0.85}")
    private double alignLlmThreshold = 0.85;

    @Value("${agent.supervisor.pass-threshold:0.88}")
    private double passThreshold = 0.88;

    @Value("${agent.supervisor.min-discount-rate:0.50}")
    private double minDiscountRate = 0.50;

    public RuleBasedPlanValidator(ConfigActionInferencer actionInferencer) {
        this(actionInferencer, new ToolSetResolver(new ToolRegistry()));
    }

    @Autowired
    public RuleBasedPlanValidator(ConfigActionInferencer actionInferencer, ToolSetResolver toolSetResolver) {
        this.actionInferencer = actionInferencer;
        this.toolSetResolver = toolSetResolver;
    }

    public RuleBasedValidationResult validate(String userQuery, List<PlanStep> steps) {
        if (steps == null || steps.isEmpty()) {
            return new RuleBasedValidationResult(
                    RuleValidationDecision.REPLAN,
                    0.0,
                    0.0,
                    0.0,
                    0.0,
                    0.0,
                    List.of("缺少所有执行步骤，需要重新规划"),
                    List.of("Planner 未生成步骤"),
                    List.of(),
                    "规则校验失败：步骤为空"
            );
        }

        ConfigActionInference queryInference = actionInferencer.infer(userQuery);
        Set<String> plannedActions = extractPlannedActions(steps);
        List<String> violations = validateRules(queryInference, steps, plannedActions);
        List<String> warnings = new ArrayList<>();

        Set<String> requiredActions = queryInference.requiredActionNames();
        double actionCoverage = coverage(requiredActions, plannedActions);
        List<String> missingSteps = buildMissingActionMessages(queryInference, plannedActions);

        Set<String> stepKeywords = inferStepKeywords(steps);
        double keywordOverlap = coverage(queryInference.intentKeywords(), stepKeywords);
        double alignScore = (actionCoverage * 0.70) + (keywordOverlap * 0.30);

        double ruleScore = computeRuleScore(violations, warnings);
        double supervisorScore = (ruleScore * 0.50) + (alignScore * 0.50);
        RuleValidationDecision decision = decide(ruleScore, alignScore, supervisorScore);

        if (decision == RuleValidationDecision.REPLAN && missingSteps.isEmpty()) {
            missingSteps = new ArrayList<>(violations);
        }

        String comment = "规则分 %.2f，对齐分 %.2f，总分 %.2f".formatted(
                ruleScore, alignScore, supervisorScore);
        log.info("[RuleBasedPlanValidator] decision={}, ruleScore={}, alignScore={}, actionCoverage={}, keywordOverlap={}",
                decision, ruleScore, alignScore, actionCoverage, keywordOverlap);

        return new RuleBasedValidationResult(
                decision,
                ruleScore,
                alignScore,
                actionCoverage,
                keywordOverlap,
                supervisorScore,
                List.copyOf(missingSteps),
                List.copyOf(violations),
                List.copyOf(warnings),
                comment
        );
    }

    private RuleValidationDecision decide(double ruleScore, double alignScore, double supervisorScore) {
        if (ruleScore < ruleBlockThreshold) {
            return RuleValidationDecision.REPLAN;
        }
        if (alignScore < alignReplanThreshold) {
            return RuleValidationDecision.REPLAN;
        }
        if (alignScore < alignLlmThreshold) {
            return RuleValidationDecision.LLM_RECHECK;
        }
        if (supervisorScore >= passThreshold) {
            return RuleValidationDecision.PASS;
        }
        return RuleValidationDecision.LLM_RECHECK;
    }

    private Set<String> extractPlannedActions(List<PlanStep> steps) {
        return steps.stream()
                .map(PlanStep::action)
                .filter(Objects::nonNull)
                .filter(action -> !action.isBlank())
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private List<String> validateRules(ConfigActionInference queryInference,
                                       List<PlanStep> steps,
                                       Set<String> plannedActions) {
        List<String> violations = new ArrayList<>();
        validateActionWhitelist(queryInference, plannedActions, violations);
        validateStepIdsAndDependencies(steps, violations);
        validateRuleParams(queryInference.params(), collectStepParams(steps), violations);
        return violations;
    }

    private void validateActionWhitelist(ConfigActionInference queryInference,
                                         Set<String> plannedActions,
                                         List<String> violations) {
        Set<String> candidateActions = toolSetResolver.resolveActionNames(queryInference);
        for (String action : plannedActions) {
            if (!candidateActions.contains(action)) {
                violations.add("当前活动类型 " + queryInference.activityType() + " 不支持 action：" + action);
            }
        }
    }

    private void validateStepIdsAndDependencies(List<PlanStep> steps, List<String> violations) {
        Set<Integer> ids = new HashSet<>();
        for (PlanStep step : steps) {
            if (step.stepId() <= 0) {
                violations.add("stepId 必须从 1 开始：" + step.stepId());
            }
            if (!ids.add(step.stepId())) {
                violations.add("stepId 重复：" + step.stepId());
            }
        }
        for (PlanStep step : steps) {
            if (step.dependsOn() == null) {
                continue;
            }
            for (Integer dependency : step.dependsOn()) {
                if (dependency == null || !ids.contains(dependency)) {
                    violations.add("步骤 " + step.stepId() + " 依赖不存在的 stepId：" + dependency);
                } else if (dependency >= step.stepId()) {
                    violations.add("步骤 " + step.stepId() + " 依赖顺序不合法：" + dependency);
                }
            }
        }
    }

    private void validateRuleParams(Map<String, Object> queryParams,
                                    Map<String, Object> stepParams,
                                    List<String> violations) {
        Map<String, Object> params = new java.util.LinkedHashMap<>(queryParams);
        params.putAll(stepParams);

        Double threshold = numberValue(params.get("threshold"));
        Double discount = numberValue(params.get("discount"));
        if (threshold != null && discount != null) {
            if (threshold <= 0 || discount <= 0) {
                violations.add("满减门槛和优惠金额必须大于 0");
            }
            if (discount >= threshold) {
                violations.add("满减优惠金额必须小于门槛金额");
            }
        }

        Double discountRate = numberValue(params.get("discountRate"));
        if (discountRate != null) {
            if (discountRate <= 0 || discountRate > 1) {
                violations.add("折扣率必须在 0 到 1 之间");
            } else if (discountRate < minDiscountRate) {
                violations.add("折扣率不能低于 %.2f".formatted(minDiscountRate));
            }
        }

        Double totalCount = numberValue(params.get("totalCount"));
        if (totalCount != null && totalCount <= 0) {
            violations.add("优惠券发放数量必须大于 0");
        }
    }

    private Map<String, Object> collectStepParams(List<PlanStep> steps) {
        java.util.LinkedHashMap<String, Object> params = new java.util.LinkedHashMap<>();
        for (PlanStep step : steps) {
            if (step.params() != null) {
                params.putAll(step.params());
            }
        }
        return params;
    }

    private double computeRuleScore(List<String> violations, List<String> warnings) {
        double score = 1.0 - (violations.size() * 0.35) - (warnings.size() * 0.05);
        return Math.max(0.0, score);
    }

    private List<String> buildMissingActionMessages(ConfigActionInference inference, Set<String> plannedActions) {
        List<String> messages = new ArrayList<>();
        for (RequiredAction action : inference.requiredActions()) {
            if (action.level() == RequirementLevel.OPTIONAL) {
                continue;
            }
            if (!plannedActions.contains(action.action())) {
                messages.add("缺少 " + action.action() + "：" + action.reason());
            }
        }
        return messages;
    }

    private Set<String> inferStepKeywords(List<PlanStep> steps) {
        String text = steps.stream()
                .map(step -> String.join(" ",
                        nullToBlank(step.action()),
                        nullToBlank(step.description()),
                        step.params() == null ? "" : step.params().toString()))
                .collect(Collectors.joining("\n"));
        return actionInferencer.extractIntentKeywords(text);
    }

    private double coverage(Set<String> required, Set<String> actual) {
        if (required == null || required.isEmpty()) {
            return 1.0;
        }
        if (actual == null || actual.isEmpty()) {
            return 0.0;
        }
        long matched = required.stream().filter(actual::contains).count();
        return (double) matched / required.size();
    }

    private Double numberValue(Object value) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Double.parseDouble(text);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private String nullToBlank(String value) {
        return value == null ? "" : value;
    }
}
