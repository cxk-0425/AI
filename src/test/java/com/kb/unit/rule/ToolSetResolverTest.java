package com.kb.unit.rule;

import com.kb.agent.rule.ConfigActionInference;
import com.kb.agent.rule.ConfigActionInferencer;
import com.kb.agent.rule.ToolDescriptor;
import com.kb.agent.rule.ToolRegistry;
import com.kb.agent.rule.ToolSetResolver;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("unit")
@DisplayName("ToolSetResolver 单元测试")
class ToolSetResolverTest {

    private final ConfigActionInferencer inferencer = new ConfigActionInferencer();
    private final ToolSetResolver resolver = new ToolSetResolver(new ToolRegistry());

    @Test
    @DisplayName("满减活动应召回创建活动和配置规则工具")
    void resolve_fullReduction_shouldReturnRuleTools() {
        ConfigActionInference inference = inferencer.infer("创建满减活动，满100减20");

        List<String> tools = resolver.resolve(inference).stream()
                .map(ToolDescriptor::name)
                .toList();

        assertThat(tools).contains("createActivity", "configureActivityRules");
    }

    @Test
    @DisplayName("优惠券活动应召回创建优惠券工具")
    void resolve_coupon_shouldReturnCouponTools() {
        ConfigActionInference inference = inferencer.infer("创建COUPON活动并发放100张券");

        List<String> tools = resolver.resolve(inference).stream()
                .map(ToolDescriptor::name)
                .toList();

        assertThat(tools).contains("createActivity", "createCoupon");
    }
}
