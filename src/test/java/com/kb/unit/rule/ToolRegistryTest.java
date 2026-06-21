package com.kb.unit.rule;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kb.agent.rule.ToolDescriptor;
import com.kb.agent.rule.ToolRegistry;
import com.kb.model.McpToolDefinition;
import com.kb.repository.McpToolDefinitionRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("unit")
@DisplayName("ToolRegistry 单元测试")
class ToolRegistryTest {

    @Test
    @DisplayName("无仓储时应从 JSON 种子加载默认工具")
    void allTools_withoutRepository_shouldLoadDefaultToolsFromResource() {
        ToolRegistry registry = new ToolRegistry();

        Optional<ToolDescriptor> createActivity = registry.findByName("createActivity");

        assertThat(createActivity).isPresent();
        assertThat(createActivity.get().apiPath()).isEqualTo("/api/v1/activities");
        assertThat(createActivity.get().httpMethod()).isEqualTo("POST");
    }

    @Test
    @DisplayName("注册工具应 upsert 并激活工具定义")
    void registerTool_shouldUpsertDefinition() {
        McpToolDefinitionRepository repository = inMemoryRepository();
        ToolRegistry registry = new ToolRegistry(repository, new ObjectMapper());
        McpToolDefinition existing = McpToolDefinition.builder()
                .id(UUID.randomUUID())
                .toolName("customTool")
                .description("old")
                .httpMethod("GET")
                .apiPath("/old")
                .version(1)
                .status(McpToolDefinition.ToolStatus.ACTIVE)
                .build();
        repository.save(existing);

        McpToolDefinition saved = registry.registerTool(McpToolDefinition.builder()
                .toolName("customTool")
                .description("new")
                .httpMethod("post")
                .apiPath("/api/custom")
                .paramsJson("{\"id\":\"ID\"}")
                .build());

        assertThat(saved.getDescription()).isEqualTo("new");
        assertThat(saved.getHttpMethod()).isEqualTo("POST");
        assertThat(saved.getVersion()).isEqualTo(2);
        assertThat(saved.getStatus()).isEqualTo(McpToolDefinition.ToolStatus.ACTIVE);
        assertThat(repository.findByToolName("customTool")).contains(saved);
    }

    @Test
    @DisplayName("移除工具应将状态置为 DISABLED")
    void removeTool_shouldDisableDefinition() {
        McpToolDefinitionRepository repository = inMemoryRepository();
        ToolRegistry registry = new ToolRegistry(repository, new ObjectMapper());
        McpToolDefinition existing = McpToolDefinition.builder()
                .toolName("customTool")
                .description("tool")
                .httpMethod("GET")
                .apiPath("/api/custom")
                .status(McpToolDefinition.ToolStatus.ACTIVE)
                .build();
        repository.save(existing);

        boolean removed = registry.removeTool("customTool");

        assertThat(removed).isTrue();
        assertThat(existing.getStatus()).isEqualTo(McpToolDefinition.ToolStatus.DISABLED);
        assertThat(repository.findByToolName("customTool")).contains(existing);
    }

    @SuppressWarnings("unchecked")
    private McpToolDefinitionRepository inMemoryRepository() {
        Map<String, McpToolDefinition> definitions = new LinkedHashMap<>();
        return (McpToolDefinitionRepository) Proxy.newProxyInstance(
                McpToolDefinitionRepository.class.getClassLoader(),
                new Class<?>[]{McpToolDefinitionRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "findByToolName" -> Optional.ofNullable(definitions.get((String) args[0]));
                    case "save" -> {
                        McpToolDefinition definition = (McpToolDefinition) args[0];
                        definitions.put(definition.getToolName(), definition);
                        yield definition;
                    }
                    case "findAll" -> List.copyOf(definitions.values());
                    case "findByStatusOrderByUpdatedAtDesc" -> definitions.values().stream()
                            .filter(definition -> definition.getStatus() == args[0])
                            .toList();
                    default -> throw new UnsupportedOperationException(method.getName());
                }
        );
    }
}
