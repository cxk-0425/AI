package com.kb.controller;

import com.kb.model.SkillWorkflow;
import com.kb.service.AgentExecutionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

@Slf4j
@RestController
@RequestMapping("/api/agent/executions")
@RequiredArgsConstructor
@CrossOrigin(origins = "*")
public class AgentExecutionController {

    private final AgentExecutionService agentExecutionService;

    @PostMapping("/{executionId}/confirm-success")
    public ResponseEntity<?> confirmSuccess(@PathVariable UUID executionId) {
        try {
            SkillWorkflow workflow = agentExecutionService.confirmSuccess(executionId);
            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "message", "已沉淀为候选 Skill",
                    "workflowId", workflow.getId(),
                    "status", workflow.getStatus()
            ));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", e.getMessage()
            ));
        } catch (Exception e) {
            log.error("[AgentExecutionController] 确认执行成功失败: {}", executionId, e);
            return ResponseEntity.internalServerError().body(Map.of(
                    "success", false,
                    "message", "确认失败: " + e.getMessage()
            ));
        }
    }

    @PostMapping("/{executionId}/report-problem")
    public ResponseEntity<?> reportProblem(@PathVariable UUID executionId) {
        try {
            agentExecutionService.reportProblem(executionId);
            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "message", "已记录本次流程存在问题"
            ));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", e.getMessage()
            ));
        } catch (Exception e) {
            log.error("[AgentExecutionController] 标记执行问题失败: {}", executionId, e);
            return ResponseEntity.internalServerError().body(Map.of(
                    "success", false,
                    "message", "记录失败: " + e.getMessage()
            ));
        }
    }
}
