package com.kb.repository;

import com.kb.model.SkillWorkflow;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface SkillWorkflowRepository extends JpaRepository<SkillWorkflow, UUID> {

    List<SkillWorkflow> findTop20ByStatusInOrderByHitCountDescUpdatedAtDesc(
            Collection<SkillWorkflow.WorkflowStatus> statuses);

    Optional<SkillWorkflow> findBySourceExecutionId(UUID sourceExecutionId);
}
