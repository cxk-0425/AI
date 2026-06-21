package com.kb.repository;

import com.kb.model.SopSkillBinding;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface SopSkillBindingRepository extends JpaRepository<SopSkillBinding, UUID> {

    List<SopSkillBinding> findTop20BySopChunkIdInAndStatusOrderByConfidenceDescUpdatedAtDesc(
            Collection<String> sopChunkIds,
            SopSkillBinding.BindingStatus status);

    Optional<SopSkillBinding> findBySopChunkIdAndSkillWorkflowId(String sopChunkId, UUID skillWorkflowId);
}
