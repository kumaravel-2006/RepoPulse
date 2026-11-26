package com.repopulse.repository;

import com.repopulse.entity.PullRequestAnalysis;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface PullRequestAnalysisRepository extends JpaRepository<PullRequestAnalysis, Long> {

    @Query("""
            SELECT pa FROM PullRequestAnalysis pa
            JOIN FETCH pa.repository r
            JOIN FETCH r.user
            WHERE pa.id = :id
            """)
    Optional<PullRequestAnalysis> findWithRepositoryAndUserById(@Param("id") Long id);

    @Query("""
            SELECT pa FROM PullRequestAnalysis pa
            JOIN FETCH pa.repository
            WHERE pa.repository.id = :repositoryId
              AND pa.prNumber = :prNumber
            ORDER BY pa.id DESC
            """)
    List<PullRequestAnalysis> findByRepositoryIdAndPrNumberOrderByIdDesc(
            @Param("repositoryId") Long repositoryId,
            @Param("prNumber") int prNumber
    );

    @Query("""
            SELECT pa FROM PullRequestAnalysis pa
            JOIN FETCH pa.repository
            WHERE pa.repository.id = :repositoryId
            ORDER BY pa.id DESC
            """)
    List<PullRequestAnalysis> findByRepositoryIdOrderByIdDesc(@Param("repositoryId") Long repositoryId);

    Optional<PullRequestAnalysis> findFirstByRepositoryIdAndPrNumberAndHeadShaOrderByIdDesc(
            Long repositoryId,
            int prNumber,
            String headSha
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE PullRequestAnalysis pa
            SET pa.status = com.repopulse.entity.AnalysisStatus.RUNNING,
                pa.startedAt = :startedAt,
                pa.completedAt = null,
                pa.errorMessage = null
            WHERE pa.id = :id
              AND pa.status = com.repopulse.entity.AnalysisStatus.PENDING
            """)
    int claimPendingAnalysis(@Param("id") Long id, @Param("startedAt") Instant startedAt);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE PullRequestAnalysis pa
            SET pa.status = com.repopulse.entity.AnalysisStatus.PENDING,
                pa.errorMessage = :errorMessage
            WHERE pa.id = :id
              AND pa.status = com.repopulse.entity.AnalysisStatus.RUNNING
            """)
    int releaseRunningToPending(@Param("id") Long id, @Param("errorMessage") String errorMessage);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE PullRequestAnalysis pa
            SET pa.status = com.repopulse.entity.AnalysisStatus.FAILED,
                pa.completedAt = :completedAt,
                pa.errorMessage = :errorMessage
            WHERE pa.id = :id
              AND pa.status IN (
                  com.repopulse.entity.AnalysisStatus.PENDING,
                  com.repopulse.entity.AnalysisStatus.RUNNING
              )
            """)
    int markFailedIfNotTerminal(
            @Param("id") Long id,
            @Param("completedAt") Instant completedAt,
            @Param("errorMessage") String errorMessage
    );
}
