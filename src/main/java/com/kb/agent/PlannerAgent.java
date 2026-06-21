package com.kb.agent;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kb.agent.rule.ConfigActionInference;
import com.kb.agent.rule.ConfigActionInferencer;
import com.kb.agent.rule.ToolDescriptor;
import com.kb.agent.rule.ToolRegistry;
import com.kb.agent.rule.ToolSetResolver;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Planner Agent — 统一表述 + 步骤拆分
 * <p>
 * 职责：
 * <ol>
 *   <li>接收用户意图（配置类 query）和 SOP 上下文</li>
 *   <li>理解用户目标，从 SOP 流程中提取可执行步骤</li>
 *   <li>将每个步骤对应到可用的 MCP 工具（如 createActivity、createCoupon）</li>
 *   <li>返回有序的 {@link PlanStep} 列表</li>
 * </ol>
 *
 * 上游：{@link ConfigAgentOrchestrator}
 * 下游：{@link SupervisorAgent} 负责验证步骤完整性
 */
@Slf4j
@Service
public class PlannerAgent {

    private final ChatClient chatClient;
    private final ObjectMapper objectMapper;
    private final ConfigActionInferencer actionInferencer;
    private final ToolSetResolver toolSetResolver;

    @Value("${agent.planner.max-steps:10}")
    private int maxSteps;

    public PlannerAgent(ChatClient chatClient, ObjectMapper objectMapper) {
        this(chatClient, objectMapper, new ConfigActionInferencer(), new ToolSetResolver(new ToolRegistry()));
    }

    @Autowired
    public PlannerAgent(ChatClient chatClient,
                        ObjectMapper objectMapper,
                        ConfigActionInferencer actionInferencer,
                        ToolSetResolver toolSetResolver) {
        this.chatClient = chatClient;
        this.objectMapper = objectMapper;
        this.actionInferencer = actionInferencer;
        this.toolSetResolver = toolSetResolver;
    }

    /**
     * 根据用户意图和 SOP 上下文生成执行计划
     *
     * @param userQuery  用户的配置类请求
     * @param sopContext SopRagService 检索到的操作流程参考上下文
     * @return 有序步骤列表
     */
    public List<PlanStep> plan(String userQuery, String sopContext) {
        log.info("[PlannerAgent] 开始生成执行计划，query={}", userQuery);

        ConfigActionInference inference = actionInferencer.infer(userQuery);
        String systemPrompt = buildPlannerSystemPrompt(sopContext, inference);

        String response;
        try {
            response = chatClient.prompt()
                    .system(systemPrompt)
                    .user(buildUserPrompt(userQuery))
                    .call()
                    .content();
        } catch (Exception e) {
            log.error("[PlannerAgent] LLM 调用失败", e);
            return Collections.emptyList();
        }

        log.debug("[PlannerAgent] LLM 原始响应: {}", response);
        return parseSteps(response, userQuery);
    }

    /**
     * 基于 Supervisor 提供的缺失步骤信息重新规划
     *
     * @param userQuery    原始用户需求
     * @param sopContext   SOP 上下文
     * @param missingSteps Supervisor 反馈的缺失步骤描述列表
     * @return 补全后的步骤列表
     */
    public List<PlanStep> replan(String userQuery, String sopContext, List<String> missingSteps) {
        return replan(userQuery, sopContext, new ReplanFeedback(
                List.of(),
                missingSteps == null ? List.of() : missingSteps,
                List.of(),
                List.of(),
                "Supervisor 发现步骤缺失",
                null,
                null,
                null,
                null,
                null
        ));
    }

    /**
     * 基于 Supervisor 的结构化反馈重新规划。
     *
     * @param userQuery  原始用户需求
     * @param sopContext SOP 上下文
     * @param feedback   Supervisor 输出的原计划和修改意见
     * @return 修正后的完整步骤列表
     */
    public List<PlanStep> replan(String userQuery, String sopContext, ReplanFeedback feedback) {
        int missingCount = feedback == null || feedback.missingSteps() == null
                ? 0 : feedback.missingSteps().size();
        log.info("[PlannerAgent] 执行补充规划，缺失步骤数: {}", missingCount);

        String response;
        try {
            response = chatClient.prompt()
                    .system(buildPlannerSystemPrompt(sopContext, actionInferencer.infer(userQuery)))
                    .user(buildReplanUserPrompt(userQuery, feedback))
                    .call()
                    .content();
        } catch (Exception e) {
            log.error("[PlannerAgent] 补充规划 LLM 调用失败", e);
            return buildDefaultStep(userQuery);
        }

        return parseSteps(response, userQuery);
    }

    // ======================== 私有方法 ========================

    private String buildPlannerSystemPrompt(String sopContext, ConfigActionInference inference) {
        List<ToolDescriptor> candidateTools = toolSetResolver.resolve(inference);
        return """
                你是一个营销活动配置规划专家。你的任务是将用户的营销配置需求分解为具体、可执行的步骤列表。
                
                【活动类型】
                %s
                
                【本次候选 MCP 工具】
                %s
                
                【SOP 参考流程】
                %s
                
                【输出要求】
                请以 JSON 数组格式输出步骤列表，每个步骤包含以下字段：
                - stepId: 步骤序号（从 1 开始的整数）
                - action: 对应工具名称（必须是可用工具列表中的一个）
                - description: 该步骤的详细执行描述（中文，包含具体参数值）
                - params: 该步骤从用户需求中能确定的参数键值对（JSON 对象）
                - dependsOn: 前置步骤的 stepId 列表（如无则为空数组 []）
                
                【注意】
                - 只返回 JSON 数组，不要有任何额外说明文字
                - action 只能从"本次候选 MCP 工具"中选择
                - 如果候选工具不足以完成需求，请返回 action=NEED_MORE_TOOLS，并在 params.missingCapability 说明缺失能力
                - 步骤数量控制在 %d 以内
                - 参数值尽量从用户输入中提取，无法确定的用 "待用户确认" 占位
                - 创建活动后才能创建优惠券（dependsOn 中填写 createActivity 步骤的 stepId）
                """.formatted(inference.activityType(), formatCandidateTools(candidateTools), sopContext, maxSteps);
    }

    private String formatCandidateTools(List<ToolDescriptor> tools) {
        if (tools == null || tools.isEmpty()) {
            return "- NEED_MORE_TOOLS: 候选工具为空，请说明缺失能力";
        }
        return String.join("\n", tools.stream().map(tool -> {
            String params = tool.params().isEmpty()
                    ? "无参数说明"
                    : tool.params().entrySet().stream()
                    .map(entry -> entry.getKey() + "=" + entry.getValue())
                    .collect(java.util.stream.Collectors.joining(", "));
            return "- %s: %s 参数：%s".formatted(tool.name(), tool.description(), params);
        }).toList());
    }

    private String buildUserPrompt(String userQuery) {
        return "请为以下营销配置需求生成执行步骤计划：\n\n用户需求：" + userQuery;
    }

    private String buildReplanUserPrompt(String userQuery, ReplanFeedback feedback) {
        ReplanFeedback safeFeedback = feedback == null
                ? new ReplanFeedback(List.of(), List.of(), List.of(), List.of(), "", null, null, null, null, null)
                : feedback;
        String originalStepsJson = toJson(safeFeedback.originalSteps());
        String missingDesc = formatList(safeFeedback.missingSteps());
        String violationDesc = formatList(safeFeedback.violations());
        String warningDesc = formatList(safeFeedback.warnings());

        return """
                用户需求：
                %s
                
                原始执行计划 JSON：
                %s
                
                Supervisor 校验结果：
                - 审核说明：%s
                - 规则分：%s
                - 对齐分：%s
                - 动作覆盖度：%s
                - 关键词重叠度：%s
                - 综合分：%s
                
                缺失步骤：
                %s
                
                规则违规：
                %s
                
                警告信息：
                %s
                
                修改要求：
                1. 基于原始执行计划修正，不要丢弃已经正确的步骤。
                2. 补齐缺失动作，修正规则违规和参数问题。
                3. 保持 stepId 从 1 开始连续递增。
                4. 修正 dependsOn，确保依赖 stepId 存在且顺序合理。
                5. 返回完整 JSON 数组，不要只返回变更片段，不要输出额外说明。
                """.formatted(
                userQuery,
                originalStepsJson,
                blankToDash(safeFeedback.comment()),
                formatScore(safeFeedback.ruleScore()),
                formatScore(safeFeedback.alignScore()),
                formatScore(safeFeedback.actionCoverage()),
                formatScore(safeFeedback.keywordOverlap()),
                formatScore(safeFeedback.supervisorScore()),
                missingDesc,
                violationDesc,
                warningDesc
        );
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(value == null ? List.of() : value);
        } catch (Exception e) {
            log.warn("[PlannerAgent] 序列化 replan 原计划失败", e);
            return "[]";
        }
    }

    private String formatList(List<String> items) {
        if (items == null || items.isEmpty()) {
            return "- 无";
        }
        return String.join("\n", items.stream().map(item -> "- " + item).toList());
    }

    private String formatScore(Double score) {
        return score == null ? "-" : "%.2f".formatted(score);
    }

    private String blankToDash(String text) {
        return text == null || text.isBlank() ? "-" : text;
    }

    private List<PlanStep> parseSteps(String response, String userQuery) {
        if (response == null || response.isBlank()) {
            return buildDefaultStep(userQuery);
        }

        // 提取 JSON 数组部分（LLM 有时会带前缀说明）
        String jsonStr = extractJson(response);
        if (jsonStr == null) {
            log.warn("[PlannerAgent] 无法从响应中提取 JSON，原始响应: {}", response);
            return buildDefaultStep(userQuery);
        }

        try {
            List<PlanStep> steps = objectMapper.readValue(jsonStr, new TypeReference<>() {});
            log.info("[PlannerAgent] 成功解析 {} 个步骤", steps.size());
            return steps;
        } catch (Exception e) {
            log.error("[PlannerAgent] JSON 解析失败: {}", jsonStr, e);
            return buildDefaultStep(userQuery);
        }
    }

    /**
     * 从 LLM 响应中提取 JSON 数组
     */
    private String extractJson(String response) {
        int start = response.indexOf('[');
        int end = response.lastIndexOf(']');
        if (start >= 0 && end > start) {
            return response.substring(start, end + 1);
        }
        return null;
    }

    /**
     * 兜底：生成一个通用的默认步骤（当解析失败时）
     */
    private List<PlanStep> buildDefaultStep(String userQuery) {
        return List.of(new PlanStep(
                1,
                "createActivity",
                "根据用户需求创建营销活动：" + userQuery,
                java.util.Map.of("description", userQuery),
                Collections.emptyList()
        ));
    }
}
