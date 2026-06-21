package com.kb.mcp;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kb.agent.rule.ToolRegistry;
import com.kb.model.McpToolDefinition;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.function.FunctionToolCallback;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 根据工具注册表动态生成 Spring AI ToolCallback。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DynamicMcpToolProvider {

    private static final ParameterizedTypeReference<Map<String, Object>> MAP_INPUT_TYPE =
            new ParameterizedTypeReference<>() {};

    private final ToolRegistry toolRegistry;
    private final MarketingApiClient marketingApiClient;
    private final ObjectMapper objectMapper;

    public List<ToolCallback> activeToolCallbacks() {
        return toolRegistry.activeDefinitions().stream()
                .map(this::toToolCallback)
                .toList();
    }

    private ToolCallback toToolCallback(McpToolDefinition definition) {
        return FunctionToolCallback
                .builder(definition.getToolName(),
                        (Map<String, Object> args) -> marketingApiClient.executeTool(definition, args))
                .description(definition.getDescription())
                .inputType(MAP_INPUT_TYPE)
                .inputSchema(inputSchema(definition))
                .build();
    }

    private String inputSchema(McpToolDefinition definition) {
        if (definition.getRequestSchemaJson() != null && !definition.getRequestSchemaJson().isBlank()) {
            return definition.getRequestSchemaJson();
        }

        Map<String, String> params = parseParams(definition.getParamsJson());
        Map<String, Object> properties = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : params.entrySet()) {
            properties.put(entry.getKey(), Map.of(
                    "type", "string",
                    "description", entry.getValue()
            ));
        }

        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        schema.put("additionalProperties", true);
        try {
            return objectMapper.writeValueAsString(schema);
        } catch (Exception e) {
            log.warn("[DynamicMcpToolProvider] 构建工具 schema 失败: {}", definition.getToolName(), e);
            return "{\"type\":\"object\",\"additionalProperties\":true}";
        }
    }

    private Map<String, String> parseParams(String paramsJson) {
        if (paramsJson == null || paramsJson.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(paramsJson, new TypeReference<LinkedHashMap<String, String>>() {});
        } catch (Exception e) {
            log.warn("[DynamicMcpToolProvider] 解析工具参数失败: {}", paramsJson, e);
            return Map.of();
        }
    }
}
