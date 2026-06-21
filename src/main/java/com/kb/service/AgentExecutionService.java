package com.kb.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kb.agent.PlanStep;
import com.kb.model.AgentExecutionTrace;
import com.kb.model.SopChunkReference;
import com.kb.model.SopSkillBinding;
import com.kb.model.SkillWorkflow;
import com.kb.repository.AgentExecutionTraceRepository;
import com.kb.repository.SopSkillBindingRepository;
import com.kb.repository.SkillWorkflowRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 记录 CONFIG 链路执行轨迹，并在用户确认成功后沉淀候选 Skill。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentExecutionService {

    private final AgentExecutionTraceRepository traceRepository;
    private final SkillWorkflowRepository skillWorkflowRepository;
    private final SopSkillBindingRepository sopSkillBindingRepository;
    private final ObjectMapper objectMapper;

    @Transactional
    public UUID createPendingExecution(String userQuery,
                                       List<String> sopSources,
                                       List<PlanStep> steps,
                                       String executionPath,
                                       String matchReason,
                                       double matchConfidence) {
        return createPendingExecution(userQuery, sopSources, List.of(), steps,
                executionPath, matchReason, matchConfidence);
    }

    @Transactional
    public UUID createPendingExecution(String userQuery,
                                       List<String> sopSources,
                                       List<SopChunkReference> sopMatches,
                                       List<PlanStep> steps,
                                       String executionPath,
                                       String matchReason,
                                       double matchConfidence) {
        try {
            AgentExecutionTrace trace = AgentExecutionTrace.builder()
                    .id(UUID.randomUUID())
                    .userQuery(userQuery)
                    .sopSourcesJson(objectMapper.writeValueAsString(sopSources))
                    .sopMatchesJson(objectMapper.writeValueAsString(sopMatches))
                    .planStepsJson(objectMapper.writeValueAsString(steps))
                    .executionPath(executionPath)
                    .matchReason(matchReason)
                    .matchConfidence(matchConfidence)
                    .status(AgentExecutionTrace.TraceStatus.PENDING_CONFIRMATION)
                    .build();
            traceRepository.save(trace);
            log.info("[AgentExecutionService] 已创建待确认执行轨迹: {}", trace.getId());
            return trace.getId();
        } catch (Exception e) {
            throw new IllegalStateException("保存执行轨迹失败", e);
        }
    }

    @Transactional
    public SkillWorkflow confirmSuccess(UUID executionId) {
        AgentExecutionTrace trace = traceRepository.findById(executionId)
                .orElseThrow(() -> new IllegalArgumentException("未找到执行记录: " + executionId));

        trace.setStatus(AgentExecutionTrace.TraceStatus.CONFIRMED_SUCCESS);
        trace.setConfirmedAt(LocalDateTime.now());
        traceRepository.save(trace);

        SkillWorkflow workflow = skillWorkflowRepository.findBySourceExecutionId(executionId)
                .orElseGet(() -> buildCandidateWorkflow(trace));
        skillWorkflowRepository.save(workflow);
        bindSopChunksToWorkflow(trace, workflow);
        log.info("[AgentExecutionService] 执行轨迹 {} 已沉淀为候选 Skill: {}",
                executionId, workflow.getId());
        return workflow;
    }

    @Transactional
    public void reportProblem(UUID executionId) {
        AgentExecutionTrace trace = traceRepository.findById(executionId)
                .orElseThrow(() -> new IllegalArgumentException("未找到执行记录: " + executionId));
        trace.setStatus(AgentExecutionTrace.TraceStatus.REPORTED_PROBLEM);
        traceRepository.save(trace);
        log.info("[AgentExecutionService] 执行轨迹 {} 已标记为有问题", executionId);
    }

    private SkillWorkflow buildCandidateWorkflow(AgentExecutionTrace trace) {
        List<PlanStep> steps = parseSteps(trace.getPlanStepsJson());
        return SkillWorkflow.builder()
                .id(UUID.randomUUID())
                .sourceExecutionId(trace.getId())
                .intentSignature(buildIntentSignature(trace.getUserQuery(), steps))
                .userQuery(trace.getUserQuery())
                .sopSourcesJson(trace.getSopSourcesJson())
                .sopMatchesJson(trace.getSopMatchesJson())
                .planStepsJson(trace.getPlanStepsJson())
                .actionsSignature(buildActionsSignature(steps))
                .status(SkillWorkflow.WorkflowStatus.CANDIDATE)
                .hitCount(0)
                .build();
    }

    private List<PlanStep> parseSteps(String stepsJson) {
        try {
            return objectMapper.readValue(stepsJson, new TypeReference<>() {});
        } catch (Exception e) {
            log.warn("[AgentExecutionService] 解析执行步骤失败，将保存空动作签名", e);
            return List.of();
        }
    }

    private List<SopChunkReference> parseSopMatches(String matchesJson) {
        if (matchesJson == null || matchesJson.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(matchesJson, new TypeReference<>() {});
        } catch (Exception e) {
            log.warn("[AgentExecutionService] 解析 SOP 命中快照失败，将跳过 SOP-Skill 绑定", e);
            return List.of();
        }
    }

    private void bindSopChunksToWorkflow(AgentExecutionTrace trace, SkillWorkflow workflow) {
        List<SopChunkReference> sopMatches = parseSopMatches(trace.getSopMatchesJson());
        if (sopMatches.isEmpty()) {
            log.info("[AgentExecutionService] 执行轨迹 {} 没有 SOP chunk 快照，跳过绑定", trace.getId());
            return;
        }

        for (SopChunkReference match : sopMatches) {
            if (match.sopChunkId() == null || match.sopChunkId().isBlank()) {
                continue;
            }
            SopSkillBinding binding = sopSkillBindingRepository
                    .findBySopChunkIdAndSkillWorkflowId(match.sopChunkId(), workflow.getId())
                    .orElseGet(() -> SopSkillBinding.builder()
                            .id(UUID.randomUUID())
                            .sopChunkId(match.sopChunkId())
                            .skillWorkflowId(workflow.getId())
                            .hitCount(0)
                            .build());

            binding.setSopDocId(match.sopDocId());
            binding.setSopNodeId(match.sopNodeId());
            binding.setActionsSignature(workflow.getActionsSignature());
            binding.setBindingType(SopSkillBinding.BindingType.CONFIRMED);
            binding.setStatus(SopSkillBinding.BindingStatus.ACTIVE);
            binding.setConfidence(1.0);
            sopSkillBindingRepository.save(binding);
        }
        log.info("[AgentExecutionService] 已为 Skill {} 写入 {} 条 SOP 绑定",
                workflow.getId(), sopMatches.size());
    }

    private String buildActionsSignature(List<PlanStep> steps) {
        return steps.stream()
                .map(PlanStep::action)
                .collect(Collectors.joining(","));
    }

    private String buildIntentSignature(String query, List<PlanStep> steps) {
        String actionPart = buildActionsSignature(steps);
        String intentPart = normalizeIntent(query);
        String signature = intentPart + "|" + actionPart;
        return signature.length() > 256 ? signature.substring(0, 256) : signature;
    }

    private String normalizeIntent(String query) {
        if (query == null || query.isBlank()) {
            return "unknown";
        }
        String normalized = query.toLowerCase(Locale.ROOT)
                .replaceAll("(?i)ACT[_-]?[A-Za-z0-9]+", "ACT_ID")
                .replaceAll("\\d+", "N")
                .replaceAll("\\s+", "");
        Map<String, String> labels = Map.of(
                "满减", "full_reduction",
                "折扣", "discount",
                "优惠券", "coupon",
                "上线", "toggle_status",
                "修改", "update"
        );
        return labels.entrySet().stream()
                .filter(e -> normalized.contains(e.getKey()))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(normalized.length() > 64 ? normalized.substring(0, 64) : normalized);
    }
}
