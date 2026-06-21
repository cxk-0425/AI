package com.kb.controller;

import com.kb.agent.rule.ToolRegistry;
import com.kb.model.McpToolDefinition;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * MCP 工具注册表管理接口。
 */
@Slf4j
@RestController
@RequestMapping("/api/mcp/tools")
@RequiredArgsConstructor
@CrossOrigin(origins = "*")
public class McpToolController {

    private final ToolRegistry toolRegistry;

    @GetMapping
    public ResponseEntity<?> listTools(@RequestParam(defaultValue = "true") boolean activeOnly) {
        return ResponseEntity.ok(Map.of(
                "success", true,
                "data", activeOnly ? toolRegistry.activeDefinitions() : toolRegistry.allDefinitions()
        ));
    }

    @GetMapping("/{toolName}")
    public ResponseEntity<?> getTool(@PathVariable String toolName) {
        return toolRegistry.getToolDefinition(toolName)
                .<ResponseEntity<?>>map(definition -> ResponseEntity.ok(Map.of(
                        "success", true,
                        "data", definition
                )))
                .orElseGet(() -> ResponseEntity.status(404).body(Map.of(
                        "success", false,
                        "message", "未找到工具: " + toolName
                )));
    }

    @PostMapping
    public ResponseEntity<?> registerTool(@RequestBody McpToolDefinition definition) {
        try {
            McpToolDefinition saved = toolRegistry.registerTool(definition);
            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "message", "工具已注册",
                    "data", saved
            ));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", e.getMessage()
            ));
        } catch (Exception e) {
            log.error("[McpToolController] 注册工具失败: {}",
                    definition == null ? null : definition.getToolName(), e);
            return ResponseEntity.internalServerError().body(Map.of(
                    "success", false,
                    "message", "注册工具失败: " + e.getMessage()
            ));
        }
    }

    @DeleteMapping("/{toolName}")
    public ResponseEntity<?> removeTool(@PathVariable String toolName) {
        try {
            boolean removed = toolRegistry.removeTool(toolName);
            if (!removed) {
                return ResponseEntity.status(404).body(Map.of(
                        "success", false,
                        "message", "未找到工具: " + toolName
                ));
            }
            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "message", "工具已移除",
                    "toolName", toolName
            ));
        } catch (Exception e) {
            log.error("[McpToolController] 移除工具失败: {}", toolName, e);
            return ResponseEntity.internalServerError().body(Map.of(
                    "success", false,
                    "message", "移除工具失败: " + e.getMessage()
            ));
        }
    }
}
