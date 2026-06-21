package com.kb.agent.rule;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kb.model.McpToolDefinition;
import com.kb.repository.McpToolDefinitionRepository;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * MCP 工具注册表。
 * <p>
 * 工具定义以数据库为准，支持运行时注册、移除和查询；默认工具只作为启动种子，
 * 用于初始化空库或单元测试 fallback。
 */
@Slf4j
@Component
public class ToolRegistry {

    private static final String DEFAULT_TOOL_RESOURCE = "mcp/default-tools.json";

    private final McpToolDefinitionRepository repository;
    private final ObjectMapper objectMapper;
    private final List<ToolDescriptor> fallbackTools;

    public ToolRegistry() {
        this(null, new ObjectMapper());
    }

    @Autowired
    public ToolRegistry(McpToolDefinitionRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.fallbackTools = defaultTools();
    }

    @PostConstruct
    public void seedDefaultTools() {
        if (repository == null) {
            return;
        }
        for (ToolDescriptor tool : fallbackTools) {
            repository.findByToolName(tool.name()).orElseGet(() -> {
                McpToolDefinition definition = toEntity(tool);
                log.info("[ToolRegistry] 初始化默认 MCP 工具定义: {}", tool.name());
                return repository.save(definition);
            });
        }
    }

    public McpToolDefinition registerTool(McpToolDefinition definition) {
        validateDefinition(definition);
        if (repository == null) {
            throw new IllegalStateException("当前运行环境未配置工具定义仓储，无法动态注册工具");
        }

        McpToolDefinition target = repository.findByToolName(definition.getToolName())
                .orElseGet(McpToolDefinition::new);
        copyMutableFields(definition, target);
        if (target.getVersion() == null) {
            target.setVersion(1);
        } else if (target.getId() != null) {
            target.setVersion(target.getVersion() + 1);
        }
        if (target.getStatus() == null) {
            target.setStatus(McpToolDefinition.ToolStatus.ACTIVE);
        }
        return repository.save(target);
    }

    public boolean removeTool(String name) {
        if (repository == null) {
            throw new IllegalStateException("当前运行环境未配置工具定义仓储，无法动态移除工具");
        }
        Optional<McpToolDefinition> existing = repository.findByToolName(name);
        existing.ifPresent(definition -> {
            definition.setStatus(McpToolDefinition.ToolStatus.DISABLED);
            repository.save(definition);
        });
        return existing.isPresent();
    }

    public Optional<McpToolDefinition> getToolDefinition(String name) {
        if (repository != null) {
            try {
                return repository.findByToolName(name);
            } catch (Exception e) {
                log.warn("[ToolRegistry] 查询工具定义失败，name={}", name, e);
            }
        }
        return fallbackTools.stream()
                .filter(tool -> tool.name().equals(name))
                .map(this::toEntity)
                .findFirst();
    }

    public List<McpToolDefinition> allDefinitions() {
        if (repository != null) {
            try {
                return repository.findAll();
            } catch (Exception e) {
                log.warn("[ToolRegistry] 查询全部工具定义失败，使用默认工具定义", e);
            }
        }
        return fallbackTools.stream().map(this::toEntity).toList();
    }

    public List<McpToolDefinition> activeDefinitions() {
        if (repository != null) {
            try {
                List<McpToolDefinition> dbTools =
                        repository.findByStatusOrderByUpdatedAtDesc(McpToolDefinition.ToolStatus.ACTIVE);
                return dbTools.isEmpty() ? fallbackTools.stream().map(this::toEntity).toList() : dbTools;
            } catch (Exception e) {
                log.warn("[ToolRegistry] 从数据库加载 ACTIVE 工具定义失败，使用默认工具定义", e);
            }
        }
        return fallbackTools.stream().map(this::toEntity).toList();
    }

    public List<ToolDescriptor> allTools() {
        return activeDefinitions().stream().map(this::toDescriptor).toList();
    }

    public Optional<ToolDescriptor> findByName(String name) {
        return getToolDefinition(name)
                .filter(def -> def.getStatus() == McpToolDefinition.ToolStatus.ACTIVE)
                .map(this::toDescriptor);
    }

    private List<ToolDescriptor> defaultTools() {
        try (InputStream inputStream = new ClassPathResource(DEFAULT_TOOL_RESOURCE).getInputStream()) {
            List<McpToolDefinition> definitions = objectMapper.readValue(inputStream, new TypeReference<>() {});
            return definitions.stream()
                    .map(definition -> {
                        if (definition.getStatus() == null) {
                            definition.setStatus(McpToolDefinition.ToolStatus.ACTIVE);
                        }
                        return toDescriptor(definition);
                    })
                    .toList();
        } catch (Exception e) {
            log.warn("[ToolRegistry] 加载默认 MCP 工具资源失败: {}", DEFAULT_TOOL_RESOURCE, e);
            return List.of();
        }
    }

    private McpToolDefinition toEntity(ToolDescriptor tool) {
        return McpToolDefinition.builder()
                .toolName(tool.name())
                .description(tool.description())
                .activityTypes(joinActivityTypes(tool.activityTypes()))
                .actionTags(String.join(",", tool.actionTags()))
                .intentKeywords(String.join(",", tool.intentKeywords()))
                .paramsJson(writeJson(tool.params()))
                .httpMethod(tool.httpMethod())
                .apiPath(tool.apiPath())
                .requestSchemaJson(tool.requestSchemaJson())
                .responseSchemaJson(tool.responseSchemaJson())
                .riskLevel(tool.riskLevel())
                .version(1)
                .status(McpToolDefinition.ToolStatus.ACTIVE)
                .build();
    }

    private ToolDescriptor toDescriptor(McpToolDefinition definition) {
        return new ToolDescriptor(
                definition.getToolName(),
                definition.getDescription(),
                parseActivityTypes(definition.getActivityTypes()),
                parseCsv(definition.getActionTags()),
                parseCsv(definition.getIntentKeywords()),
                parseParams(definition.getParamsJson()),
                definition.getHttpMethod(),
                definition.getApiPath(),
                definition.getRequestSchemaJson(),
                definition.getResponseSchemaJson(),
                definition.getRiskLevel()
        );
    }

    private String joinActivityTypes(Set<ActivityType> activityTypes) {
        return activityTypes.stream().map(ActivityType::name).collect(Collectors.joining(","));
    }

    private Set<ActivityType> parseActivityTypes(String text) {
        Set<ActivityType> result = new LinkedHashSet<>();
        for (String item : parseCsv(text)) {
            try {
                result.add(ActivityType.valueOf(item));
            } catch (IllegalArgumentException ignored) {
                result.add(ActivityType.UNKNOWN);
            }
        }
        return result.isEmpty() ? Set.of(ActivityType.UNKNOWN) : result;
    }

    private Set<String> parseCsv(String text) {
        if (text == null || text.isBlank()) {
            return Set.of();
        }
        return java.util.Arrays.stream(text.split(","))
                .map(String::trim)
                .filter(item -> !item.isBlank())
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private Map<String, String> parseParams(String paramsJson) {
        if (paramsJson == null || paramsJson.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(paramsJson, new TypeReference<LinkedHashMap<String, String>>() {});
        } catch (Exception e) {
            log.warn("[ToolRegistry] 解析工具参数 JSON 失败: {}", paramsJson, e);
            return Map.of();
        }
    }

    private String writeJson(Map<String, String> value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("序列化工具参数失败", e);
        }
    }

    private void validateDefinition(McpToolDefinition definition) {
        if (definition == null) {
            throw new IllegalArgumentException("工具定义不能为空");
        }
        if (definition.getToolName() == null || definition.getToolName().isBlank()) {
            throw new IllegalArgumentException("toolName 不能为空");
        }
        if (definition.getDescription() == null || definition.getDescription().isBlank()) {
            throw new IllegalArgumentException("description 不能为空");
        }
        if (definition.getHttpMethod() == null || definition.getHttpMethod().isBlank()) {
            throw new IllegalArgumentException("httpMethod 不能为空");
        }
        if (definition.getApiPath() == null || definition.getApiPath().isBlank()) {
            throw new IllegalArgumentException("apiPath 不能为空");
        }
        if (!definition.getToolName().matches("[A-Za-z][A-Za-z0-9_]{0,127}")) {
            throw new IllegalArgumentException("toolName 只能包含字母、数字、下划线，并以字母开头");
        }
    }

    private void copyMutableFields(McpToolDefinition source, McpToolDefinition target) {
        target.setToolName(source.getToolName());
        target.setDescription(source.getDescription());
        target.setActivityTypes(source.getActivityTypes());
        target.setActionTags(source.getActionTags());
        target.setIntentKeywords(source.getIntentKeywords());
        target.setParamsJson(source.getParamsJson());
        target.setHttpMethod(source.getHttpMethod().toUpperCase(java.util.Locale.ROOT));
        target.setApiPath(source.getApiPath());
        target.setRequestSchemaJson(source.getRequestSchemaJson());
        target.setResponseSchemaJson(source.getResponseSchemaJson());
        target.setRiskLevel(source.getRiskLevel());
        target.setStatus(source.getStatus());
    }
}
