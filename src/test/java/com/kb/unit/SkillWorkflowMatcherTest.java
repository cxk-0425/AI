package com.kb.unit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kb.agent.PlanStep;
import com.kb.agent.SkillWorkflowMatch;
import com.kb.agent.SkillWorkflowMatcher;
import com.kb.model.SopChunkReference;
import com.kb.model.SopSkillBinding;
import com.kb.model.SkillWorkflow;
import com.kb.repository.SopSkillBindingRepository;
import com.kb.repository.SkillWorkflowRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("unit")
@DisplayName("SkillWorkflowMatcher 单元测试")
class SkillWorkflowMatcherTest {

    private final SkillWorkflowMatcher matcher = new SkillWorkflowMatcher();

    @Test
    @DisplayName("SOP 中存在高置信流程时应直接产出执行步骤")
    void match_reusableFullReductionWorkflow_shouldReturnExecutableSteps() {
        String sopContext = """
                满减活动创建流程：
                1. 调用 createActivity 创建活动，type=FULL_REDUCTION；
                2. 调用 configureActivityRules 配置满减规则。
                """;

        SkillWorkflowMatch result = matcher.match("帮我创建一个双十一满减活动，满100减20", sopContext);

        assertThat(result.matched()).isTrue();
        assertThat(result.confidence()).isGreaterThanOrEqualTo(0.82);
        assertThat(result.steps()).extracting(PlanStep::action)
                .containsExactly("createActivity", "configureActivityRules");
        assertThat(result.steps().get(0).params()).containsEntry("threshold", 100);
        assertThat(result.steps().get(0).params()).containsEntry("discount", 20);
    }

    @Test
    @DisplayName("SOP 缺少工具声明时不应命中")
    void match_contextWithoutTools_shouldNotMatch() {
        String sopContext = "满减活动通常需要先创建活动，再配置满减规则。";

        SkillWorkflowMatch result = matcher.match("帮我创建满减活动，满100减20", sopContext);

        assertThat(result.matched()).isFalse();
        assertThat(result.steps()).isEmpty();
    }

    @Test
    @DisplayName("用户需求和 SOP 工具覆盖不足时不应命中")
    void match_lowCoverageWorkflow_shouldNotMatch() {
        String sopContext = """
                查询活动流程：
                1. 调用 listActivities 查询活动列表。
                """;

        SkillWorkflowMatch result = matcher.match("创建COUPON类型的优惠券活动并发放10张券", sopContext);

        assertThat(result.matched()).isFalse();
        assertThat(result.reason()).contains("阈值");
    }

    @Test
    @DisplayName("修改已有活动时可复用查询详情和更新流程")
    void match_updateExistingActivityWorkflow_shouldUseUpdatePath() {
        String sopContext = """
                活动规则修改流程：
                1. 调用 getActivityDetail 查询活动详情；
                2. 调用 updateActivity 更新活动；
                3. 调用 configureActivityRules 修改规则。
                """;

        SkillWorkflowMatch result = matcher.match("修改活动ACT_001的满减门槛从满100改为满150减30", sopContext);

        assertThat(result.matched()).isTrue();
        assertThat(result.steps()).extracting(PlanStep::action)
                .containsExactly("getActivityDetail", "updateActivity", "configureActivityRules");
        assertThat(result.steps().stream().map(PlanStep::dependsOn).toList())
                .containsExactly(List.of(), List.of(1), List.of(2));
    }

    @Test
    @DisplayName("用户确认过的候选 Skill 应优先于 SOP 片段命中")
    void match_storedCandidateWorkflow_shouldMatchBeforeSopContext() throws Exception {
        ObjectMapper objectMapper = new ObjectMapper();
        SkillWorkflowRepository repository = mock(SkillWorkflowRepository.class);
        SkillWorkflowMatcher storedMatcher = new SkillWorkflowMatcher();
        storedMatcher.setObjectMapper(objectMapper);
        storedMatcher.setSkillWorkflowRepository(repository);

        List<PlanStep> steps = List.of(
                new PlanStep(1, "createActivity", "创建满减活动", Map.of(), List.of()),
                new PlanStep(2, "configureActivityRules", "配置满减规则", Map.of(), List.of(1))
        );
        SkillWorkflow workflow = SkillWorkflow.builder()
                .id(UUID.randomUUID())
                .sourceExecutionId(UUID.randomUUID())
                .intentSignature("full_reduction|createActivity,configureActivityRules")
                .userQuery("帮我创建满减活动，满100减20")
                .planStepsJson(objectMapper.writeValueAsString(steps))
                .actionsSignature("createActivity,configureActivityRules")
                .status(SkillWorkflow.WorkflowStatus.CANDIDATE)
                .hitCount(0)
                .build();
        when(repository.findTop20ByStatusInOrderByHitCountDescUpdatedAtDesc(any()))
                .thenReturn(List.of(workflow));

        SkillWorkflowMatch result = storedMatcher.match("帮我创建满减活动，满200减50", "");

        assertThat(result.matched()).isTrue();
        assertThat(result.reason()).contains("候选 Skill");
        assertThat(result.steps()).extracting(PlanStep::action)
                .containsExactly("createActivity", "configureActivityRules");
        assertThat(workflow.getHitCount()).isEqualTo(1);
        verify(repository).save(workflow);
    }

    @Test
    @DisplayName("SOP-Skill 绑定命中时应优先复用绑定流程")
    void match_boundSopChunk_shouldMatchBeforeStoredWorkflow() throws Exception {
        ObjectMapper objectMapper = new ObjectMapper();
        SkillWorkflowRepository workflowRepository = mock(SkillWorkflowRepository.class);
        SopSkillBindingRepository bindingRepository = mock(SopSkillBindingRepository.class);
        SkillWorkflowMatcher boundMatcher = new SkillWorkflowMatcher();
        boundMatcher.setObjectMapper(objectMapper);
        boundMatcher.setSkillWorkflowRepository(workflowRepository);
        boundMatcher.setSopSkillBindingRepository(bindingRepository);

        UUID workflowId = UUID.randomUUID();
        List<PlanStep> steps = List.of(
                new PlanStep(1, "createActivity", "创建满减活动", Map.of(), List.of()),
                new PlanStep(2, "configureActivityRules", "配置满减规则", Map.of(), List.of(1))
        );
        SkillWorkflow workflow = SkillWorkflow.builder()
                .id(workflowId)
                .sourceExecutionId(UUID.randomUUID())
                .intentSignature("full_reduction|createActivity,configureActivityRules")
                .userQuery("帮我创建满减活动，满100减20")
                .planStepsJson(objectMapper.writeValueAsString(steps))
                .actionsSignature("createActivity,configureActivityRules")
                .status(SkillWorkflow.WorkflowStatus.CANDIDATE)
                .hitCount(0)
                .build();
        SopSkillBinding binding = SopSkillBinding.builder()
                .id(UUID.randomUUID())
                .sopDocId("doc-1")
                .sopChunkId("doc-1:0")
                .sopNodeId("full_reduction.create.chunk-0")
                .skillWorkflowId(workflowId)
                .actionsSignature("createActivity,configureActivityRules")
                .bindingType(SopSkillBinding.BindingType.CONFIRMED)
                .status(SopSkillBinding.BindingStatus.ACTIVE)
                .confidence(1.0)
                .hitCount(0)
                .build();

        when(bindingRepository.findTop20BySopChunkIdInAndStatusOrderByConfidenceDescUpdatedAtDesc(
                any(), eq(SopSkillBinding.BindingStatus.ACTIVE)))
                .thenReturn(List.of(binding));
        when(workflowRepository.findById(workflowId)).thenReturn(Optional.of(workflow));

        SkillWorkflowMatch result = boundMatcher.match(
                "帮我创建满减活动，满200减50",
                "空上下文也应优先走绑定",
                List.of(new SopChunkReference(
                        "doc-1", "doc-1:0", "full_reduction.create.chunk-0", "满减SOP.md",
                        0, List.of("createActivity", "configureActivityRules"), List.of("full_reduction"))));

        assertThat(result.matched()).isTrue();
        assertThat(result.reason()).contains("SOP-Skill");
        assertThat(result.steps()).extracting(PlanStep::action)
                .containsExactly("createActivity", "configureActivityRules");
        assertThat(binding.getHitCount()).isEqualTo(1);
        assertThat(workflow.getHitCount()).isEqualTo(1);
        verify(bindingRepository).save(binding);
        verify(workflowRepository).save(workflow);
    }
}
