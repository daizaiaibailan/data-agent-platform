package com.dataagent.common.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 子任务 — 系统中最小的工作单元
 * <p>
 * 一个用户的自然语言查询会被 Planner 拆成多个 SubTask，
 * 每个 SubTask 交给一个特定的 Agent 执行。
 * <p>
 * 依赖关系通过 dependsOn 列表表达，调度器按拓扑排序执行。
 * <p>
 * 示例：
 * <pre>
 *   Task 1 (sql): 查询 Q4 销售额       dependsOn: []
 *   Task 2 (sql): 查询 Q3 销售额       dependsOn: []
 *   Task 3 (code): 计算环比增长率      dependsOn: ["1", "2"]
 *   Task 4 (viz): 画对比图            dependsOn: ["1", "3"]
 * </pre>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class SubTask {

    /** 任务唯一标识，由 Planner 生成 */
    @JsonProperty("task_id")
    private String taskId;

    /** 负责执行的 Agent 类型：sql / code / viz / report */
    @JsonProperty("agent")
    private String agent;

    /** 给 Agent 的自然语言指令，必须足够具体 */
    @JsonProperty("description")
    private String description;

    /** 前置依赖任务 ID 列表，空数组表示无依赖可立即执行 */
    @JsonProperty("depends_on")
    @Builder.Default
    private List<String> dependsOn = new ArrayList<>();

    /** 当前任务状态 */
    @JsonProperty("status")
    @Builder.Default
    private TaskStatus status = TaskStatus.PENDING;

    /** 执行序号（在任务列表中的位置） */
    @JsonProperty("task_order")
    private Integer taskOrder;

    /** 任务执行产出的数据，不同 Agent 产出不同结构 */
    @JsonProperty("result")
    private Map<String, Object> result;

    /** 生成的代码文本（SQL 或 Python），用于前端展示和审查 */
    @JsonProperty("generated_code")
    private String generatedCode;

    /** 失败时的错误信息 */
    @JsonProperty("error")
    private String error;

    /** 重试次数 */
    @JsonProperty("retry_count")
    @Builder.Default
    private Integer retryCount = 0;

    /** 执行耗时（毫秒） */
    @JsonProperty("duration_ms")
    private Long durationMs;

    /** 该任务 LLM 调用花费（美分） */
    @JsonProperty("cost_cents")
    @Builder.Default
    private Integer costCents = 0;

    /** 开始执行时间 */
    @JsonProperty("started_at")
    private Instant startedAt;

    /** 完成时间 */
    @JsonProperty("completed_at")
    private Instant completedAt;

    /**
     * 创建一个新的子任务实例（Builder 快捷方式）
     */
    public static SubTask create(String agent, String description, List<String> dependsOn) {
        return SubTask.builder()
                .taskId(UUID.randomUUID().toString().substring(0, 8))
                .agent(agent)
                .description(description)
                .dependsOn(dependsOn != null ? dependsOn : List.of())
                .status(TaskStatus.PENDING)
                .build();
    }

    /**
     * 标记任务开始执行
     */
    public void markStarted() {
        this.status = TaskStatus.RUNNING;
        this.startedAt = Instant.now();
    }

    /**
     * 标记任务执行成功
     */
    public void markCompleted(Map<String, Object> result) {
        this.status = TaskStatus.COMPLETED;
        this.result = result;
        this.completedAt = Instant.now();
        if (this.startedAt != null) {
            this.durationMs = java.time.Duration.between(this.startedAt, this.completedAt).toMillis();
        }
    }

    /**
     * 标记任务执行失败
     */
    public void markFailed(String error) {
        this.status = TaskStatus.FAILED;
        this.error = error;
        this.completedAt = Instant.now();
        if (this.startedAt != null) {
            this.durationMs = java.time.Duration.between(this.startedAt, this.completedAt).toMillis();
        }
    }
}
