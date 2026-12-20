package com.repopulse.understanding.graph;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface UnderstandingViewRepository extends JpaRepository<UnderstandingView, Long> {

    Optional<UnderstandingView> findByAnalysisIdAndViewTypeAndViewKey(
            Long analysisId,
            String viewType,
            String viewKey
    );

    void deleteByAnalysisId(Long analysisId);
}
