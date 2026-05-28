package com.dataagent.persistence.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.util.UUID;

/**
 * LLM 调用日志实体 — 对应 llm_call_logs 表
 * <p>
 * 记录每一次 LLM API 调用的详细信息，用于：
 * 1. 成本分析和优化
 * 2. 调用量统计
 * 3. 问题排查
 */
@Entity
@Table(name = "llm_call_logs", indexes = {
        @Index(name = "idx_llm_logs_task", columnList = "task_id"),
        @Index(name = "idx_llm_logs_created", columnList = "created_at")
})
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LlmCallLogEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** 所属子任务 */
    @Column(name = "task_id")
    private UUID taskId;

    /** Agent 类型 */
    @Column(name = "agent_type", length = 20)
    private String agentType;

    /** 模型名称（如 gpt-4o、claude-3-5-sonnet） */
    @Column(length = 64)
    private String model;

    /** 提供商（openai / anthropic） */
    @Column(length = 32)
    private String provider;

    /** Prompt Token 数量 */
    @Column(name = "prompt_tokens")
    private Integer promptTokens;

    /** 生成 Token 数量 */
    @Column(name = "completion_tokens")
    private Integer completionTokens;

    /** 总 Token 数量 */
    @Column(name = "total_tokens")
    private Integer totalTokens;

    /** 调用延迟（毫秒） */
    @Column(name = "latency_ms")
    private Integer latencyMs;

    /** 本次调用花费（美分） */
    @Column(name = "cost_cents")
    private Integer costCents;

    /** 调用是否成功 */
    @Builder.Default
    private Boolean success = true;

    /** 失败时的错误信息 */
    @Column(columnDefinition = "TEXT")
    private String error;

    /** 调用时间 */
    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
