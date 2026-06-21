package com.kb.agent;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kb.agent.rule.ConfigActionInferencer;
import com.kb.model.SopChunkReference;
import com.kb.model.SopSkillBinding;
import com.kb.model.SkillWorkflow;
import com.kb.repository.SopSkillBindingRepository;
import com.kb.repository.SkillWorkflowRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Skill/Workflow 匹配器。
 * <p>
 * 用于在 CONFIG 链路中优先复用 SOP RAG 命中的既有流程。只有在当前请求和
 * SOP 片段高置信匹配时，才直接产出可执行 PlanStep；否则交给 PlannerAgent
 * 动态编排。
 */
@Slf4j
@Service
public class SkillWorkflowMatcher {

    private static final List<String> AVAILABLE_ACTIONS = ConfigActionInferencer.AVAILABLE_ACTIONS;

    @Value("${agent.skill.workflow-match-threshold:0.82}")
    private double matchThreshold = 0.82;

    private SkillWorkflowRepository skillWorkflowRepository;
    private SopSkillBindingRepository sopSkillBindingRepository;
    private ObjectMapper objectMapper = new ObjectMapper();
    private ConfigActionInferencer actionInferencer = new ConfigActionInferencer();

    @Autowired(required = false)
    public void setSkillWorkflowRepository(SkillWorkflowRepository skillWorkflowRepository) {
        this.skillWorkflowRepository = skillWorkflowRepository;
    }

    @Autowired(required = false)
    public void setSopSkillBindingRepository(SopSkillBindingRepository sopSkillBindingRepository) {
        this.sopSkillBindingRepository = sopSkillBindingRepository;
    }

    @Autowired(required = false)
    public void setObjectMapper(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Autowired(required = false)
    public void setActionInferencer(ConfigActionInferencer actionInferencer) {
        this.actionInferencer = actionInferencer;
    }

    /**
     * 从用户请求和 SOP RAG 上下文中匹配已沉淀流程。
     */
    public SkillWorkflowMatch match(String userQuery, String sopContext) {
        return match(userQuery, sopContext, List.of());
    }

    /**
     * 从用户请求、SOP RAG 上下文和本次命中的 SOP chunk 快照中匹配已沉淀流程。
     */
    public SkillWorkflowMatch match(String userQuery, String sopContext, List<SopChunkReference> sopMatches) {
        if (isBlank(userQuery)) {
            return SkillWorkflowMatch.notMatched(0.0, "用户请求为空");
        }

        SkillWorkflowMatch bindingMatch = matchBoundWorkflow(userQuery, sopMatches);
        if (bindingMatch.matched()) {
            return bindingMatch;
        }

        SkillWorkflowMatch storedWorkflowMatch = matchStoredWorkflow(userQuery);
        if (storedWorkflowMatch.matched()) {
            return storedWorkflowMatch;
        }

        if (isBlank(sopContext) || sopContext.contains("未在 SOP 文档库中找到")) {
            return SkillWorkflowMatch.notMatched(0.0, "缺少可用 SOP 上下文");
        }

        List<String> sopActions = extractActionsInOrder(sopContext);
        if (sopActions.isEmpty()) {
            return SkillWorkflowMatch.notMatched(0.0, "SOP 片段未声明可执行工具");
        }

        Set<String> requiredActions = inferRequiredActions(userQuery);
        if (requiredActions.isEmpty()) {
            return SkillWorkflowMatch.notMatched(0.30, "用户请求无法稳定映射到工具动作");
        }

        List<String> selectedActions = selectActions(sopActions, requiredActions);
        double coverage = computeCoverage(requiredActions, sopActions);
        double workflowSignal = hasWorkflowSignal(sopContext) ? 1.0 : 0.0;
        double toolDensity = Math.min(1.0, sopActions.size() / 3.0);
        double confidence = (coverage * 0.45) + (workflowSignal * 0.20) + (toolDensity * 0.35);

        if (confidence < matchThreshold || selectedActions.isEmpty()) {
            log.info("[SkillWorkflowMatcher] 未命中已沉淀流程，confidence={}, required={}, sopActions={}",
                    confidence, requiredActions, sopActions);
            return SkillWorkflowMatch.notMatched(confidence, "未达到已沉淀流程匹配阈值");
        }

        List<PlanStep> steps = buildSteps(userQuery, selectedActions);
        log.info("[SkillWorkflowMatcher] 命中已沉淀流程，confidence={}, actions={}", confidence, selectedActions);
        return SkillWorkflowMatch.matched(confidence, "命中 SOP 中已沉淀流程", steps);
    }

    private SkillWorkflowMatch matchBoundWorkflow(String userQuery, List<SopChunkReference> sopMatches) {
        if (sopSkillBindingRepository == null || skillWorkflowRepository == null
                || sopMatches == null || sopMatches.isEmpty()) {
            return SkillWorkflowMatch.notMatched(0.0, "未配置 SOP-Skill 绑定或无 SOP 命中");
        }

        List<String> chunkIds = sopMatches.stream()
                .map(SopChunkReference::sopChunkId)
                .filter(id -> id != null && !id.isBlank())
                .distinct()
                .toList();
        if (chunkIds.isEmpty()) {
            return SkillWorkflowMatch.notMatched(0.0, "SOP 命中缺少 chunk id");
        }

        Set<String> requiredActions = inferRequiredActions(userQuery);
        if (requiredActions.isEmpty()) {
            return SkillWorkflowMatch.notMatched(0.25, "用户请求无法稳定映射到已绑定 Skill");
        }

        List<SopSkillBinding> bindings = sopSkillBindingRepository
                .findTop20BySopChunkIdInAndStatusOrderByConfidenceDescUpdatedAtDesc(
                        chunkIds, SopSkillBinding.BindingStatus.ACTIVE);

        SopSkillBinding bestBinding = null;
        SkillWorkflow bestWorkflow = null;
        double bestConfidence = 0.0;

        for (SopSkillBinding binding : bindings) {
            SkillWorkflow workflow = skillWorkflowRepository.findById(binding.getSkillWorkflowId()).orElse(null);
            if (workflow == null || workflow.getStatus() == SkillWorkflow.WorkflowStatus.DISABLED) {
                continue;
            }
            double confidence = computeBoundWorkflowConfidence(requiredActions, binding, workflow);
            if (confidence > bestConfidence) {
                bestConfidence = confidence;
                bestBinding = binding;
                bestWorkflow = workflow;
            }
        }

        if (bestBinding == null || bestWorkflow == null || bestConfidence < matchThreshold) {
            return SkillWorkflowMatch.notMatched(bestConfidence, "未命中已绑定 SOP-Skill 流程");
        }

        List<PlanStep> steps = parseStoredSteps(bestWorkflow);
        if (steps.isEmpty()) {
            return SkillWorkflowMatch.notMatched(bestConfidence, "命中的绑定 Skill 步骤为空");
        }

        bestBinding.setHitCount((bestBinding.getHitCount() == null ? 0 : bestBinding.getHitCount()) + 1);
        bestBinding.setLastUsedAt(LocalDateTime.now());
        sopSkillBindingRepository.save(bestBinding);

        bestWorkflow.setHitCount((bestWorkflow.getHitCount() == null ? 0 : bestWorkflow.getHitCount()) + 1);
        bestWorkflow.setLastUsedAt(LocalDateTime.now());
        skillWorkflowRepository.save(bestWorkflow);

        log.info("[SkillWorkflowMatcher] 命中 SOP-Skill 绑定，chunkId={}, workflowId={}, confidence={}",
                bestBinding.getSopChunkId(), bestWorkflow.getId(), bestConfidence);
        return SkillWorkflowMatch.matched(bestConfidence,
                "命中已确认 SOP-Skill 绑定: " + bestBinding.getSopChunkId(), steps);
    }

    private double computeBoundWorkflowConfidence(Set<String> requiredActions,
                                                  SopSkillBinding binding,
                                                  SkillWorkflow workflow) {
        Set<String> storedActions = parseActionsSignature(workflow.getActionsSignature());
        if (storedActions.isEmpty()) {
            storedActions = parseActionsSignature(binding.getActionsSignature());
        }
        if (storedActions.isEmpty()) {
            return 0.0;
        }

        double coverage = (double) requiredActions.stream().filter(storedActions::contains).count()
                / requiredActions.size();
        if (coverage < 0.50) {
            return coverage;
        }

        double bindingConfidence = binding.getConfidence() == null ? 0.80 : binding.getConfidence();
        double statusBoost = workflow.getStatus() == SkillWorkflow.WorkflowStatus.ACTIVE ? 0.08 : 0.03;
        double bindingBoost = binding.getBindingType() == SopSkillBinding.BindingType.CONFIRMED ? 0.07 : 0.03;
        return Math.min(1.0, (bindingConfidence * 0.60) + (coverage * 0.25) + statusBoost + bindingBoost);
    }

    private SkillWorkflowMatch matchStoredWorkflow(String userQuery) {
        if (skillWorkflowRepository == null) {
            return SkillWorkflowMatch.notMatched(0.0, "未配置 Skill 流程存储");
        }

        Set<String> requiredActions = inferRequiredActions(userQuery);
        if (requiredActions.isEmpty()) {
            return SkillWorkflowMatch.notMatched(0.20, "用户请求无法稳定映射到已存储流程");
        }

        List<SkillWorkflow> workflows = skillWorkflowRepository.findTop20ByStatusInOrderByHitCountDescUpdatedAtDesc(
                List.of(SkillWorkflow.WorkflowStatus.ACTIVE, SkillWorkflow.WorkflowStatus.CANDIDATE));

        SkillWorkflow bestWorkflow = null;
        double bestConfidence = 0.0;
        for (SkillWorkflow workflow : workflows) {
            double confidence = computeStoredWorkflowConfidence(userQuery, requiredActions, workflow);
            if (confidence > bestConfidence) {
                bestConfidence = confidence;
                bestWorkflow = workflow;
            }
        }

        if (bestWorkflow == null || bestConfidence < matchThreshold) {
            return SkillWorkflowMatch.notMatched(bestConfidence, "未命中用户确认过的 Skill 流程");
        }

        List<PlanStep> steps = parseStoredSteps(bestWorkflow);
        if (steps.isEmpty()) {
            return SkillWorkflowMatch.notMatched(bestConfidence, "命中的 Skill 流程步骤为空");
        }

        bestWorkflow.setHitCount((bestWorkflow.getHitCount() == null ? 0 : bestWorkflow.getHitCount()) + 1);
        bestWorkflow.setLastUsedAt(LocalDateTime.now());
        skillWorkflowRepository.save(bestWorkflow);

        log.info("[SkillWorkflowMatcher] 命中已存储 Skill 流程，workflowId={}, confidence={}",
                bestWorkflow.getId(), bestConfidence);
        return SkillWorkflowMatch.matched(bestConfidence,
                "命中用户确认过的候选 Skill 流程: " + bestWorkflow.getId(), steps);
    }

    private double computeStoredWorkflowConfidence(String userQuery,
                                                   Set<String> requiredActions,
                                                   SkillWorkflow workflow) {
        Set<String> storedActions = parseActionsSignature(workflow.getActionsSignature());

        if (storedActions.isEmpty()) {
            return 0.0;
        }

        double coverage = (double) requiredActions.stream().filter(storedActions::contains).count()
                / requiredActions.size();
        double statusBoost = workflow.getStatus() == SkillWorkflow.WorkflowStatus.ACTIVE ? 0.20 : 0.08;
        double queryOverlap = computeKeywordOverlap(userQuery, workflow.getUserQuery());
        return Math.min(1.0, (coverage * 0.70) + (queryOverlap * 0.20) + statusBoost);
    }

    private Set<String> parseActionsSignature(String actionsSignature) {
        Set<String> actions = new LinkedHashSet<>();
        if (actionsSignature == null) {
            return actions;
        }
        for (String action : actionsSignature.split(",")) {
            if (!action.isBlank()) {
                actions.add(action.trim());
            }
        }
        return actions;
    }

    private double computeKeywordOverlap(String currentQuery, String storedQuery) {
        Set<String> currentKeywords = extractIntentKeywords(currentQuery);
        Set<String> storedKeywords = extractIntentKeywords(storedQuery);
        if (currentKeywords.isEmpty() || storedKeywords.isEmpty()) {
            return 0.0;
        }
        long overlap = currentKeywords.stream().filter(storedKeywords::contains).count();
        return (double) overlap / currentKeywords.size();
    }

    private Set<String> extractIntentKeywords(String query) {
        return actionInferencer.extractIntentKeywords(query);
    }

    private List<PlanStep> parseStoredSteps(SkillWorkflow workflow) {
        try {
            return objectMapper.readValue(workflow.getPlanStepsJson(), new TypeReference<>() {});
        } catch (Exception e) {
            log.warn("[SkillWorkflowMatcher] 解析已存储 Skill 步骤失败，workflowId={}", workflow.getId(), e);
            return List.of();
        }
    }

    private List<String> extractActionsInOrder(String sopContext) {
        String lowerContext = sopContext.toLowerCase(Locale.ROOT);
        return AVAILABLE_ACTIONS.stream()
                .filter(action -> lowerContext.contains(action.toLowerCase(Locale.ROOT)))
                .sorted((a, b) -> Integer.compare(
                        lowerContext.indexOf(a.toLowerCase(Locale.ROOT)),
                        lowerContext.indexOf(b.toLowerCase(Locale.ROOT))))
                .toList();
    }

    private Set<String> inferRequiredActions(String userQuery) {
        return actionInferencer.inferRequiredActionNames(userQuery);
    }

    private List<String> selectActions(List<String> sopActions, Set<String> requiredActions) {
        Set<String> selected = new LinkedHashSet<>();
        for (String action : sopActions) {
            if (requiredActions.contains(action) || isUsefulPrerequisite(action, requiredActions)) {
                selected.add(action);
            }
        }
        return new ArrayList<>(selected);
    }

    private boolean isUsefulPrerequisite(String action, Set<String> requiredActions) {
        return "createActivity".equals(action)
                && (requiredActions.contains("configureActivityRules")
                || requiredActions.contains("createCoupon")
                || requiredActions.contains("toggleActivityStatus"));
    }

    private double computeCoverage(Set<String> requiredActions, List<String> sopActions) {
        long matchedCount = requiredActions.stream().filter(sopActions::contains).count();
        return (double) matchedCount / requiredActions.size();
    }

    private boolean hasWorkflowSignal(String sopContext) {
        return containsAny(sopContext, "流程", "SOP", "步骤", "调用", "先", "然后");
    }

    private List<PlanStep> buildSteps(String userQuery, List<String> actions) {
        Map<String, Object> extractedParams = extractCommonParams(userQuery);
        List<PlanStep> steps = new ArrayList<>();

        for (int i = 0; i < actions.size(); i++) {
            String action = actions.get(i);
            List<Integer> dependsOn = i == 0 ? List.of() : List.of(i);
            steps.add(new PlanStep(
                    i + 1,
                    action,
                    buildDescription(action, userQuery),
                    extractedParams,
                    dependsOn
            ));
        }

        return steps;
    }

    private Map<String, Object> extractCommonParams(String userQuery) {
        return actionInferencer.extractCommonParams(userQuery);
    }

    private String buildDescription(String action, String userQuery) {
        return switch (action) {
            case "createActivity" -> "根据已沉淀 SOP 流程创建营销活动：" + userQuery;
            case "configureActivityRules" -> "根据已沉淀 SOP 流程配置活动规则：" + userQuery;
            case "createCoupon" -> "根据已沉淀 SOP 流程创建或发放优惠券：" + userQuery;
            case "toggleActivityStatus" -> "根据已沉淀 SOP 流程调整活动上下线状态：" + userQuery;
            case "listActivities" -> "根据已沉淀 SOP 流程查询活动列表或状态：" + userQuery;
            case "getActivityDetail" -> "根据已沉淀 SOP 流程查询活动详情：" + userQuery;
            case "updateActivity" -> "根据已沉淀 SOP 流程更新活动配置：" + userQuery;
            default -> "根据已沉淀 SOP 流程执行 " + action + "：" + userQuery;
        };
    }

    private boolean hasActivityId(String userQuery) {
        return actionInferencer.hasActivityId(userQuery);
    }

    private boolean containsAny(String text, String... keywords) {
        if (text == null) {
            return false;
        }
        for (String keyword : keywords) {
            if (text.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    private boolean isBlank(String text) {
        return text == null || text.isBlank();
    }
}
