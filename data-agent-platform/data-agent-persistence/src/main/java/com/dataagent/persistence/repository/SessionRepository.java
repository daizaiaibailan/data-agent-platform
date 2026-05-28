package com.dataagent.persistence.repository;

import com.dataagent.persistence.entity.SessionEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 会话 Repository — 基于 Spring Data JPA
 * <p>
 * 方法命名遵循 Spring Data 规范，自动生成 SQL。
 */
@Repository
public interface SessionRepository extends JpaRepository<SessionEntity, UUID> {

    /** 
     * 按用户 ID 分页查询最近的会话
     */
    Page<SessionEntity> findByUserIdOrderByCreatedAtDesc(String userId, Pageable pageable);

    /**
     * 按状态查询（用于找出僵尸会话）
     */
    List<SessionEntity> findByStatusAndCreatedAtBefore(String status, Instant threshold);

    /**
     * 查询缓存的成功结果（相同 queryHash 且未过期）
     * <p>
     * 用于避免重复计算：用户问同样的问题时直接返回历史结果。
     */
    @Query("SELECT s FROM SessionEntity s " +
           "WHERE s.queryHash = :hash " +
           "AND s.status = 'COMPLETED' " +
           "AND s.createdAt > :since " +
           "ORDER BY s.createdAt DESC")
    List<SessionEntity> findCachedResult(@Param("hash") String hash,
                                          @Param("since") Instant since);

    /**
     * 查询指定时间范围内成功完成的会话
     */
    List<SessionEntity> findByStatusAndCompletedAtAfter(String status, Instant after);

    /**
     * 查询用户最近的 N 个会话（用于上下文携带）
     */
    @Query("SELECT s FROM SessionEntity s WHERE s.userId = :userId ORDER BY s.createdAt DESC")
    List<SessionEntity> findRecentByUserId(@Param("userId") String userId, Pageable pageable);
}
