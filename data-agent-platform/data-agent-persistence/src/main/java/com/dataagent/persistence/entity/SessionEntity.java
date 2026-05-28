package com.dataagent.persistence.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 会话实体 — 对应 sessions 表
 * <p>
 * 每次用户提交一次分析请求，创建一条记录。
 * 包含原始查询、执行状态、成本统计、耗时等信息。
 */
@Entity
@Table(name = "sessions", indexes = {
        @Index(name = "idx_sessions_user", columnList = "user_id"),
        @Index(name = "idx_sessions_status", columnList = "status")
})
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SessionEntity {

    /** 会话唯一标识 */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** 用户标识 */
    @Column(name = "user_id", nullable = false, length = 128)
    private String userId;

    /** 用户的原始自然语言查询 */
    @Column(nullable = false, columnDefinition = "TEXT")
    private String query;

    /** 
     * 会话状态
     * RUNNING - 正在执行
     * COMPLETED - 执行成功
     * FAILED - 执行失败
     * CANCELLED - 被取消
     */
    @Column(length = 20, nullable = false)
    @Builder.Default
    private String status = "RUNNING";

    /** 查询哈希（SQL+参数），用于缓存命中判断 */
    @Column(name = "query_hash", length = 64)
    private String queryHash;

    /** 最终生成的报告（Markdown 格式） */
    @Column(name = "final_response", columnDefinition = "TEXT")
    private String finalResponse;

    /** 总 API 花费（美分） */
    @Column(name = "total_cost_cents")
    @Builder.Default
    private Integer totalCostCents = 0;

    /** 总耗时（毫秒） */
    @Column(name = "total_duration_ms")
    private Long totalDurationMs;

    /** 创建时间 */
    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** 完成时间 */
    @Column(name = "completed_at")
    private Instant completedAt;

    /** 错误信息（失败时填充） */
    @Column(columnDefinition = "TEXT")
    private String error;

    /** 乐观锁版本号 */
    @Version
    private Long version;

    /** 子任务列表（一对多） */
    @OneToMany(mappedBy = "session", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @Builder.Default
    private List<SubTaskEntity> subTasks = new ArrayList<>();
}
