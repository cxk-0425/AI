package com.kb.agent.rule;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 按活动类型和动作/关键词召回本次 Planner 可见工具。
 */
@Service
@RequiredArgsConstructor
public class ToolSetResolver {

    private static final int DEFAULT_TOP_K = 12;

    private final ToolRegistry toolRegistry;

    public List<ToolDescriptor> resolve(ConfigActionInference inference) {
        return resolve(inference, DEFAULT_TOP_K);
    }

    public List<ToolDescriptor> resolve(ConfigActionInference inference, int topK) {
        if (inference == null) {
            return toolRegistry.allTools().stream().limit(topK).toList();
        }

        ActivityType activityType = inference.activityType();
        Set<String> requiredActions = inference.requiredActionNames();
        Set<String> intentKeywords = inference.intentKeywords();

        List<ToolDescriptor> ranked = toolRegistry.allTools().stream()
                .filter(tool -> tool.supports(activityType))
                .sorted((left, right) -> Integer.compare(
                        score(right, requiredActions, intentKeywords, activityType),
                        score(left, requiredActions, intentKeywords, activityType)))
                .filter(tool -> score(tool, requiredActions, intentKeywords, activityType) > 0)
                .limit(topK)
                .toList();

        if (ranked.isEmpty()) {
            return toolRegistry.allTools().stream().limit(topK).toList();
        }

        Set<ToolDescriptor> selected = new LinkedHashSet<>(ranked);
        for (String action : requiredActions) {
            toolRegistry.findByName(action)
                    .filter(tool -> tool.supports(activityType))
                    .ifPresent(selected::add);
        }
        return selected.stream().limit(topK).toList();
    }

    public Set<String> resolveActionNames(ConfigActionInference inference) {
        return resolve(inference).stream()
                .map(ToolDescriptor::name)
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
    }

    private int score(ToolDescriptor tool,
                      Set<String> requiredActions,
                      Set<String> intentKeywords,
                      ActivityType activityType) {
        int score = 0;
        if (tool.activityTypes().contains(activityType)) {
            score += 4;
        }
        if (requiredActions != null && requiredActions.contains(tool.name())) {
            score += 10;
        }
        if (requiredActions != null) {
            score += overlapCount(requiredActions, tool.actionTags()) * 6;
        }
        if (intentKeywords != null) {
            score += overlapCount(intentKeywords, tool.intentKeywords()) * 3;
        }
        if (tool.activityTypes().contains(ActivityType.GENERAL)) {
            score += 1;
        }
        return score;
    }

    private int overlapCount(Set<String> left, Set<String> right) {
        int count = 0;
        for (String item : left) {
            if (right.contains(item)) {
                count++;
            }
        }
        return count;
    }
}
