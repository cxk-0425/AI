package com.kb.unit;

import com.kb.agent.ConfigAgentOrchestrator;
import com.kb.agent.PlanStep;
import com.kb.agent.PlannerAgent;
import com.kb.agent.ReplanFeedback;
import com.kb.agent.SkillAgent;
import com.kb.agent.SupervisorAgent;
import com.kb.agent.ValidationResult;
import com.kb.agent.rule.RuleBasedPlanValidator;
import com.kb.agent.rule.RuleBasedValidationResult;
import com.kb.agent.rule.RuleValidationDecision;
import com.kb.service.AgentExecutionService;
import com.kb.service.SopRagService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("unit")
@DisplayName("ConfigAgentOrchestrator 单元测试")
class ConfigAgentOrchestratorTest {

    private SopRagService sopRagService;
    private PlannerAgent plannerAgent;
    private SupervisorAgent supervisorAgent;
    private SkillAgent skillAgent;
    private RuleBasedPlanValidator ruleBasedPlanValidator;
    private AgentExecutionService agentExecutionService;
    private ConfigAgentOrchestrator orchestrator;

    @BeforeEach
    void setUp() {
        sopRagService = mock(SopRagService.class);
        plannerAgent = mock(PlannerAgent.class);
        supervisorAgent = mock(SupervisorAgent.class);
        skillAgent = mock(SkillAgent.class);
        ruleBasedPlanValidator = mock(RuleBasedPlanValidator.class);
        agentExecutionService = mock(AgentExecutionService.class);
        orchestrator = new ConfigAgentOrchestrator(
                sopRagService,
                plannerAgent,
                supervisorAgent,
                skillAgent,
                ruleBasedPlanValidator,
                agentExecutionService
        );
    }

    @Test
    @DisplayName("拿到 SOP 后应直接走 Planner 和 Supervisor")
    void execute_shouldAlwaysPlanAfterSopRetrieval() {
        String query = "帮我创建满减活动，满100减20";
        String sopContext = "满减流程：createActivity -> configureActivityRules";
        List<PlanStep> plannedSteps = List.of(
                new PlanStep(1, "createActivity", "创建活动", Map.of(), List.of()),
                new PlanStep(2, "configureActivityRules", "配置规则", Map.of(), List.of(1))
        );

        when(sopRagService.retrieveSopChunks(query)).thenReturn(List.of());
        when(sopRagService.buildSopContext(anyList())).thenReturn(sopContext);
        when(sopRagService.extractChunkReferences(anyList())).thenReturn(List.of());
        when(plannerAgent.plan(query, sopContext)).thenReturn(plannedSteps);
        when(ruleBasedPlanValidator.validate(query, plannedSteps)).thenReturn(rulePass());
        UUID executionId = UUID.randomUUID();
        when(agentExecutionService.createPendingExecution(
                eq(query), anyList(), anyList(), eq(plannedSteps), eq("PLANNER"), any(), eq(0.0)))
                .thenReturn(executionId);

        orchestrator.execute(query, new SseEmitter());

        verify(plannerAgent).plan(query, sopContext);
        verify(ruleBasedPlanValidator).validate(query, plannedSteps);
        verify(supervisorAgent, never()).validate(any(), anyList());
        verify(skillAgent).execute(eq(plannedSteps), any(SseEmitter.class), eq(executionId));
    }

    @Test
    @DisplayName("Supervisor 发现缺失步骤时应触发重规划")
    void execute_whenSupervisorFindsMissingSteps_shouldReplan() {
        String query = "帮我创建一个复杂活动";
        String sopContext = "复杂活动 SOP";
        List<PlanStep> plannedSteps = List.of(
                new PlanStep(1, "createActivity", "创建活动", Map.of(), List.of())
        );
        List<PlanStep> replannedSteps = List.of(
                new PlanStep(1, "createActivity", "创建活动", Map.of(), List.of()),
                new PlanStep(2, "configureActivityRules", "补充配置规则", Map.of(), List.of(1))
        );

        when(sopRagService.retrieveSopChunks(query)).thenReturn(List.of());
        when(sopRagService.buildSopContext(anyList())).thenReturn(sopContext);
        when(sopRagService.extractChunkReferences(anyList())).thenReturn(List.of());
        when(plannerAgent.plan(query, sopContext)).thenReturn(plannedSteps);
        when(ruleBasedPlanValidator.validate(query, plannedSteps))
                .thenReturn(ruleReplan(List.of("缺少规则配置步骤"), "对齐分过低"));
        when(plannerAgent.replan(eq(query), eq(sopContext), any(ReplanFeedback.class))).thenReturn(replannedSteps);
        when(ruleBasedPlanValidator.validate(query, replannedSteps)).thenReturn(rulePass());
        UUID executionId = UUID.randomUUID();
        when(agentExecutionService.createPendingExecution(
                eq(query), anyList(), anyList(), eq(replannedSteps), eq("PLANNER"), any(), eq(0.0)))
                .thenReturn(executionId);

        orchestrator.execute(query, new SseEmitter());

        verify(plannerAgent).plan(query, sopContext);
        verify(ruleBasedPlanValidator).validate(query, plannedSteps);
        verify(plannerAgent).replan(eq(query), eq(sopContext), any(ReplanFeedback.class));
        verify(ruleBasedPlanValidator).validate(query, replannedSteps);
        verify(supervisorAgent, never()).validate(any(), anyList());
        verify(skillAgent).execute(eq(replannedSteps), any(SseEmitter.class), eq(executionId));
    }

    private RuleBasedValidationResult rulePass() {
        return new RuleBasedValidationResult(
                RuleValidationDecision.PASS,
                1.0, 1.0, 1.0, 1.0, 1.0,
                List.of(), List.of(), List.of(),
                "规则分 1.00，对齐分 1.00，总分 1.00"
        );
    }

    private RuleBasedValidationResult ruleReplan(List<String> missingSteps, String comment) {
        return new RuleBasedValidationResult(
                RuleValidationDecision.REPLAN,
                1.0, 0.5, 0.5, 0.5, 0.75,
                missingSteps, List.of(), List.of(),
                comment
        );
    }
}
