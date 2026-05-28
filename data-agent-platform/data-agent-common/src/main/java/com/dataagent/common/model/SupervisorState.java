package com.dataagent.common.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 编排器全局状态 — 贯穿整个分析流程的状态对象
 * <p>
 * 这是 LangGraph StateGraph 对应的 Java 实现。
 * 状态在 Supervisor 的各个节点之间流转，每个节点读取并修改状态。
 * <p>
 * 状态流转路径：
 * <pre>
 *   INIT → (clarify) → [needsClarification? → 追问返回 : 继续]
 *        → (plan) → tasks 列表生成
 *        → (dispatch) → 并发执行各 Agent
 *        → (merge) → 汇总生成报告
 *        → COMPLETED
 * </pre>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SupervisorState {

    // ==================== 会话标识 ====================

    /** 会话唯一标识 */
    private String sessionId;

    /** 用户标识 */
    private String userId;

    /** 用户原始自然语言问题 */
    private String userQuery;

    // ==================== 澄清阶段 ====================

    /** 是否需要向用户追问（需求不明确时置 true） */
    @Builder.Default
    private boolean needsClarification = false;

    /** 追问问题文本 */
    private String clarificationQuestion;

    // ==================== 规划阶段 ====================

    /** Planner 拆解出的子任务列表（DAG） */
    @Builder.Default
    private List<SubTask> tasks = new ArrayList<>();

    // ==================== 执行阶段 ====================

    /** 
     * 已完成的任务列表（按完成顺序排列）
     * 线程安全的列表，支持多 Agent 并发写入
     */
    @Builder.Default
    private List<SubTask> completedTasks = 
            Collections.synchronizedList(new ArrayList<>());

    /** 
     * 中间结果缓存（taskId → 该任务的产出数据）
     * 下游 Agent 从这里读取前置任务的数据
     */
    @Builder.Default
    private Map<String, Map<String, Object>> intermediateResults = 
            new ConcurrentHashMap<>();

    /** 
     * 生成图表列表（由 VizAgent 产出）
     */
    @Builder.Default
    private List<Map<String, Object>> charts = 
            Collections.synchronizedList(new ArrayList<>());

    // ==================== 汇总阶段 ====================

    /** 最终报告（Markdown 格式） */
    private String finalResponse;

    /** 报告中的关键数字（锁定数据，防 LLM 编造） */
    @Builder.Default
    private Map<String, Object> lockedNumbers = new ConcurrentHashMap<>();

    // ==================== 统计信息 ====================

    /** 总花费（美分） */
    @Builder.Default
    private Integer totalCostCents = 0;

    /** 总耗时（毫秒） */
    private Long totalDurationMs;

    /** 各 Agent 的耗时统计 */
    @Builder.Default
    private Map<String, Long> agentDurations = new ConcurrentHashMap<>();

    /** 会话开始时间 */
    @Builder.Default
    private Instant startedAt = Instant.now();

    /** 会话完成时间 */
    private Instant completedAt;

    /** 是否已完成 */
    @Builder.Default
    private boolean isComplete = false;

    /** 执行过程中的错误列表 */
    @Builder.Default
    private List<String> errors = Collections.synchronizedList(new ArrayList<>());

    /**
     * 创建新会话的工厂方法
     */
    public static SupervisorState create(String sessionId, String userQuery, String userId) {
        return SupervisorState.builder()
                .sessionId(sessionId != null ? sessionId : UUID.randomUUID().toString())
                .userQuery(userQuery)
                .userId(userId != null ? userId : "anonymous")
                .startedAt(Instant.now())
                .build();
    }

    /**
     * 记录子任务完成
     */
    public void recordTaskCompletion(SubTask task) {
        this.completedTasks.add(task);
        if (task.getResult() != null) {
            this.intermediateResults.put(task.getTaskId(), task.getResult());
        }
        if (task.getCostCents() != null) {
            this.totalCostCents += task.getCostCents();
        }
        if (task.getDurationMs() != null) {
            this.agentDurations.merge(task.getAgent(), task.getDurationMs(), Long::sum);
        }
    }

    /**
     * 获取前置任务的数据，供下游 Agent 使用
     * @param taskId 前置任务ID
     * @return 前置任务产出的数据，如果不存在返回空 Map
     */
    public Map<String, Object> getDataFromTask(String taskId) {
        return this.intermediateResults.getOrDefault(taskId, Collections.emptyMap());
    }

    /**
     * 标记流程完成
     */
    public void markComplete() {
        this.isComplete = true;
        this.completedAt = Instant.now();
        this.totalDurationMs = java.time.Duration.between(this.startedAt, this.completedAt).toMillis();
    }

    /**
     * 添加执行步骤（用于前端展示执行过程）
     */
    public List<Map<String, Object>> getExecutionSteps() {
        List<Map<String, Object>> steps = new ArrayList<>();
        for (SubTask task : completedTasks) {
            steps.add(Map.of(
                    "taskId", task.getTaskId(),
                    "agent", task.getAgent(),
                    "description", task.getDescription(),
                    "status", task.getStatus().getValue(),
                    "generatedCode", task.getGeneratedCode() != null ? task.getGeneratedCode() : "",
                    "durationMs", task.getDurationMs() != null ? task.getDurationMs() : 0,
                    "startedAt", task.getStartedAt() != null ? task.getStartedAt().toString() : "",
                    "completedAt", task.getCompletedAt() != null ? task.getCompletedAt().toString() : ""
            ));
        }
        return steps;
    }
}
