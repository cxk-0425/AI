package com.kb.repository;

import com.kb.model.AgentExecutionTrace;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface AgentExecutionTraceRepository extends JpaRepository<AgentExecutionTrace, UUID> {
}
