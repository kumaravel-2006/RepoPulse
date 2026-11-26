package com.repopulse.repository;

import com.repopulse.entity.PushEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface PushEventRepository extends JpaRepository<PushEvent, Long> {

    @Query("""
            SELECT p FROM PushEvent p
            JOIN FETCH p.repository
            WHERE p.repository.id = :repositoryId
            ORDER BY p.createdAt DESC, p.id DESC
            """)
    List<PushEvent> findByRepositoryIdOrderByCreatedAtDesc(@Param("repositoryId") Long repositoryId);
}
