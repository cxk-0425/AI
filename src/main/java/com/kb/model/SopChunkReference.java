package com.kb.model;

import java.util.List;

/**
 * CONFIG 链路一次 SOP RAG 命中的结构化快照。
 * <p>
 * 用于把向量库中的 SOP chunk 和用户确认成功后的 SkillWorkflow 显式绑定起来。
 */
public record SopChunkReference(
        String sopDocId,
        String sopChunkId,
        String sopNodeId,
        String filename,
        Integer chunkIndex,
        List<String> actions,
        List<String> intentTags
) {
}
