package com.kb.repository;

import com.kb.model.McpToolDefinition;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface McpToolDefinitionRepository extends JpaRepository<McpToolDefinition, UUID> {

    List<McpToolDefinition> findByStatusOrderByUpdatedAtDesc(McpToolDefinition.ToolStatus status);

    Optional<McpToolDefinition> findByToolName(String toolName);
}
