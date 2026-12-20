package com.repopulse.understanding.graph;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CodeNodeRepository extends JpaRepository<CodeNode, Long> {

    List<CodeNode> findByAnalysisId(Long analysisId);

    List<CodeNode> findByAnalysisIdAndKind(Long analysisId, NodeKind kind);

    void deleteByAnalysisId(Long analysisId);
}
