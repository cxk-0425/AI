package com.kb.unit.rule;

import com.kb.agent.rule.ConfigActionInference;
import com.kb.agent.rule.ConfigActionInferencer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("unit")
@DisplayName("ConfigActionInferencer 单元测试")
class ConfigActionInferencerTest {

    private final ConfigActionInferencer inferencer = new ConfigActionInferencer();

    @Test
    @DisplayName("创建满减活动应推断创建和规则配置动作")
    void infer_fullReductionCreate_shouldExtractActionsAndParams() {
        ConfigActionInference result = inferencer.infer("帮我创建一个双十一满减活动，满100减20");

        assertThat(result.requiredActionNames())
                .containsExactly("createActivity", "configureActivityRules");
        assertThat(result.activityType().name()).isEqualTo("FULL_REDUCTION");
        assertThat(result.intentKeywords()).contains("create", "full_reduction");
        assertThat(result.params())
                .containsEntry("threshold", 100)
                .containsEntry("discount", 20)
                .containsEntry("activityType", "FULL_REDUCTION");
    }

    @Test
    @DisplayName("只说配置满减且没有 activityId 时应补创建活动")
    void infer_ruleConfigWithoutActivityId_shouldRequireCreateActivity() {
        ConfigActionInference result = inferencer.infer("配置满100减20");

        assertThat(result.requiredActionNames())
                .containsExactly("configureActivityRules", "createActivity");
    }

    @Test
    @DisplayName("修改已有活动应推断查询详情和更新动作")
    void infer_updateExistingActivity_shouldRequireDetailAndUpdate() {
        ConfigActionInference result = inferencer.infer("修改活动ACT_001的满减门槛从满100改为满150减30");

        assertThat(result.requiredActionNames())
                .contains("getActivityDetail", "updateActivity", "configureActivityRules");
        assertThat(result.params())
                .containsEntry("activityId", "ACT_001")
                .containsEntry("threshold", 150)
                .containsEntry("discount", 30);
    }

    @Test
    @DisplayName("上线活动应推断状态切换动作和 enabled=true")
    void infer_enableActivity_shouldExtractEnabledFlag() {
        ConfigActionInference result = inferencer.infer("上线ACT_001");

        assertThat(result.requiredActionNames()).containsExactly("toggleActivityStatus");
        assertThat(result.activityType().name()).isEqualTo("UNKNOWN");
        assertThat(result.params())
                .containsEntry("activityId", "ACT_001")
                .containsEntry("enabled", true);
        assertThat(result.intentKeywords()).contains("enable");
    }
}
