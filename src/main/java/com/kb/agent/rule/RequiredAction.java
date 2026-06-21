package com.kb.agent.rule;

/**
 * 从用户配置意图中推断出的必要动作。
 */
public record RequiredAction(
        String action,
        RequirementLevel level,
        String reason
) {
}
