package com.dataagent.persistence.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * 子任务实体 — 对应 sub_tasks 表
 * <p>
 * 每个子任务记录：哪个 Agent 执行的、执行了什么、结果如何。
 */
@Entity
@Table(name = "sub_tasks", indexes = {
        @Index(name = "idx_sub_tasks_session", columnList = "session_id"),
        @Index(name = "idx_sub_tasks_status", columnList = "status")
})
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SubTaskEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** 所属会话 */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "session_id", nullable = false)
    private SessionEntity session;

    /** 执行顺序编号 */
    @Column(name = "task_order", nullable = false)
    private Integer taskOrder;

    /** Agent 类型：sql / code / viz / report */
    @Column(name = "agent_type", nullable = false, length = 20)
    private String agentType;

    /** 任务描述（自然语言指令） */
    @Column(nullable = false, columnDefinition = "TEXT")
    private String description;

    /** 前置依赖的任务 ID（逗号分隔的字符串） */
    @Column(name = "depends_on", length = 500)
    private String dependsOn;

    /** 任务状态 */
    @Column(length = 20, nullable = false)
    @Builder.Default
    private String status = "PENDING";

    /** 生成的代码（SQL 或 Python） */
    @Column(name = "generated_code", columnDefinition = "TEXT")
    private String generatedCode;

    /** 输出数据（JSON） */
    @Column(name = "output_data", columnDefinition = "JSON")
    @JdbcTypeCode(SqlTypes.JSON)
    private Map<String, Object> outputData;

    /** 错误信息 */
    @Column(columnDefinition = "TEXT")
    private String error;

    /** 重试次数 */
    @Column(name = "retry_count")
    @Builder.Default
    private Integer retryCount = 0;

    /** 执行耗时（毫秒） */
    @Column(name = "duration_ms")
    private Integer durationMs;

    /** LLM 调用次数 */
    @Column(name = "llm_calls")
    @Builder.Default
    private Integer llmCalls = 0;

    /** LLM API 花费（美分） */
    @Column(name = "cost_cents")
    @Builder.Default
    private Integer costCents = 0;

    /** 开始执行时间 */
    @Column(name = "started_at")
    private Instant startedAt;

    /** 完成时间 */
    @Column(name = "completed_at")
    private Instant completedAt;
}
