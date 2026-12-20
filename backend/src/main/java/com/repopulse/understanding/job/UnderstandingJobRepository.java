package com.repopulse.understanding.job;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface UnderstandingJobRepository extends JpaRepository<UnderstandingJobEntity, Long> {

    Optional<UnderstandingJobEntity> findTopByAnalysisIdOrderByCreatedAtDescIdDesc(Long analysisId);
}
