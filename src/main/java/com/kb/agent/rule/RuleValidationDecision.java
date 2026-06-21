package com.kb.agent.rule;

/**
 * 规则型 Supervisor 的下一步决策。
 */
public enum RuleValidationDecision {
    PASS,
    REPLAN,
    LLM_RECHECK
}
