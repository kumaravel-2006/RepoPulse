package com.repopulse.understanding.graph;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CodeEdgeRepository extends JpaRepository<CodeEdge, Long> {

    List<CodeEdge> findByAnalysisId(Long analysisId);

    List<CodeEdge> findByAnalysisIdAndType(Long analysisId, EdgeType type);

    void deleteByAnalysisId(Long analysisId);
}
