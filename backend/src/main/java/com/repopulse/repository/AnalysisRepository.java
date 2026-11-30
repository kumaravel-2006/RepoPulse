package com.repopulse.repository;

import com.repopulse.entity.Analysis;
import com.repopulse.entity.AnalysisStatus;
import com.repopulse.entity.GitHubRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface AnalysisRepository extends JpaRepository<Analysis, Long> {

    List<Analysis> findByRepository(GitHubRepository repository);

    List<Analysis> findByStatus(AnalysisStatus status);

    @Query("SELECT a FROM Analysis a JOIN FETCH a.repository r LEFT JOIN FETCH r.user WHERE a.id = :id")
    Optional<Analysis> findWithRepositoryById(@Param("id") Long id);

    @Query("SELECT a FROM Analysis a JOIN FETCH a.repository WHERE a.repository.id = :repositoryId ORDER BY a.id DESC")
    List<Analysis> findByRepositoryIdOrderByIdDesc(@Param("repositoryId") Long repositoryId);

    @Query("""
            SELECT a FROM Analysis a
            JOIN FETCH a.repository
            WHERE a.repository.id = :repositoryId
              AND a.status = :status
            ORDER BY a.id DESC
            """)
    List<Analysis> findByRepositoryIdAndStatusOrderByIdDesc(
            @Param("repositoryId") Long repositoryId,
            @Param("status") AnalysisStatus status
    );

    @EntityGraph(attributePaths = "repository")
    Optional<Analysis> findFirstByRepositoryIdOrderByIdDesc(Long repositoryId);

    @Query("SELECT a FROM Analysis a JOIN FETCH a.repository ORDER BY a.id DESC")
    List<Analysis> findAllWithRepositoryOrderByIdDesc();

    @Query("SELECT a FROM Analysis a JOIN FETCH a.repository WHERE a.status = :status ORDER BY a.id DESC")
    List<Analysis> findByStatusWithRepositoryOrderByIdDesc(@Param("status") AnalysisStatus status);

    /**
     * Atomically transitions a PENDING analysis to RUNNING so at most one worker claims execution.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE Analysis a
            SET a.status = com.repopulse.entity.AnalysisStatus.RUNNING,
                a.startedAt = :startedAt,
                a.completedAt = null,
                a.errorMessage = null
            WHERE a.id = :analysisId
              AND a.status = com.repopulse.entity.AnalysisStatus.PENDING
            """)
    int claimPendingAnalysis(
            @Param("analysisId") Long analysisId,
            @Param("startedAt") Instant startedAt
    );

    /**
     * Releases a RUNNING analysis back to PENDING when a transient failure triggers a Kafka retry.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE Analysis a
            SET a.status = com.repopulse.entity.AnalysisStatus.PENDING,
                a.errorMessage = :errorMessage
            WHERE a.id = :analysisId
              AND a.status = com.repopulse.entity.AnalysisStatus.RUNNING
            """)
    int releaseRunningToPending(
            @Param("analysisId") Long analysisId,
            @Param("errorMessage") String errorMessage
    );

    /**
     * Marks a non-terminal analysis as FAILED without overwriting an already COMPLETED or FAILED record.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE Analysis a
            SET a.status = com.repopulse.entity.AnalysisStatus.FAILED,
                a.completedAt = :completedAt,
                a.errorMessage = :errorMessage
            WHERE a.id = :analysisId
              AND a.status IN (
                  com.repopulse.entity.AnalysisStatus.PENDING,
                  com.repopulse.entity.AnalysisStatus.RUNNING
              )
            """)
    int markFailedIfNotTerminal(
            @Param("analysisId") Long analysisId,
            @Param("completedAt") Instant completedAt,
            @Param("errorMessage") String errorMessage
    );
}