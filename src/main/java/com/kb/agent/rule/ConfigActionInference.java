package com.kb.agent.rule;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 配置类请求的规则推断结果。
 */
public record ConfigActionInference(
        ActivityType activityType,
        Set<RequiredAction> requiredActions,
        Set<String> intentKeywords,
        Map<String, Object> params,
        List<String> warnings
) {
    public Set<String> requiredActionNames() {
        return requiredActions.stream()
                .map(RequiredAction::action)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    public Set<String> mustActionNames() {
        return requiredActions.stream()
                .filter(action -> action.level() == RequirementLevel.MUST)
                .map(RequiredAction::action)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }
}
