package com.repopulse.repository;

import com.repopulse.entity.GitHubRepository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface GitHubRepositoryRepository
        extends JpaRepository<GitHubRepository, Long> {

    Optional<GitHubRepository> findByGithubId(Long githubId);

    @Query("SELECT r FROM GitHubRepository r JOIN FETCH r.user ORDER BY r.updatedAt DESC")
    List<GitHubRepository> findAllWithUserOrderByUpdatedAtDesc();

    @Query("SELECT r FROM GitHubRepository r JOIN FETCH r.user WHERE r.user.id = :userId ORDER BY r.updatedAt DESC")
    List<GitHubRepository> findByUserIdWithUserOrderByUpdatedAtDesc(@Param("userId") Long userId);

    @Query("SELECT r FROM GitHubRepository r JOIN FETCH r.user WHERE r.id = :id")
    Optional<GitHubRepository> findWithUserById(@Param("id") Long id);
}