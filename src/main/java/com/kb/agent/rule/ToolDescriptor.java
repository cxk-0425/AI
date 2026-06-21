package com.kb.agent.rule;

import java.util.Map;
import java.util.Set;

/**
 * Planner 可见工具描述。
 */
public record ToolDescriptor(
        String name,
        String description,
        Set<ActivityType> activityTypes,
        Set<String> actionTags,
        Set<String> intentKeywords,
        Map<String, String> params,
        String httpMethod,
        String apiPath,
        String requestSchemaJson,
        String responseSchemaJson,
        String riskLevel
) {
    public ToolDescriptor(
            String name,
            String description,
            Set<ActivityType> activityTypes,
            Set<String> actionTags,
            Set<String> intentKeywords,
            Map<String, String> params) {
        this(name, description, activityTypes, actionTags, intentKeywords, params,
                null, null, null, null, null);
    }

    public boolean supports(ActivityType activityType) {
        if (activityTypes.contains(ActivityType.GENERAL)) {
            return true;
        }
        if (activityType == null || activityType == ActivityType.UNKNOWN) {
            return true;
        }
        return activityTypes.contains(activityType);
    }
}
