package com.dataagent.common.model;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * SSE 事件协议 — 前后端实时通信的事件类型体系
 * <p>
 * 使用 Jackson 多态序列化：根据 type 字段自动匹配子类。
 * 前端 EventSource 根据 event 字段路由到不同的 UI 更新逻辑。
 * <p>
 * 事件流示例：
 * <pre>
 *   planning_started → task_started → task_completed → ... → completed
 * </pre>
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = AgentEvent.PlanningStarted.class, name = "planning_started"),
        @JsonSubTypes.Type(value = AgentEvent.PlanningCompleted.class, name = "planning_completed"),
        @JsonSubTypes.Type(value = AgentEvent.TaskStarted.class, name = "task_started"),
        @JsonSubTypes.Type(value = AgentEvent.TaskProgress.class, name = "task_progress"),
        @JsonSubTypes.Type(value = AgentEvent.TaskCompleted.class, name = "task_completed"),
        @JsonSubTypes.Type(value = AgentEvent.TaskFailed.class, name = "task_failed"),
        @JsonSubTypes.Type(value = AgentEvent.ReportChunk.class, name = "report_chunk"),
        @JsonSubTypes.Type(value = AgentEvent.ChartReady.class, name = "chart_ready"),
        @JsonSubTypes.Type(value = AgentEvent.ClarificationNeeded.class, name = "clarification_needed"),
        @JsonSubTypes.Type(value = AgentEvent.Completed.class, name = "completed"),
        @JsonSubTypes.Type(value = AgentEvent.Error.class, name = "error"),
})
public interface AgentEvent {

    // ──────────── 规划阶段 ────────────

    /** Planner 开始拆解任务 */
    @Data @NoArgsConstructor @AllArgsConstructor
    class PlanningStarted implements AgentEvent {
        private String sessionId;
        private String userQuery;
    }

    /** Planner 拆解完成，返回子任务数量 */
    @Data @NoArgsConstructor @AllArgsConstructor
    class PlanningCompleted implements AgentEvent {
        private int taskCount;
        private List<Map<String, Object>> tasks; // 子任务摘要列表
    }

    // ──────────── 执行阶段 ────────────

    /** 某个子任务开始执行 */
    @Data @NoArgsConstructor @AllArgsConstructor
    class TaskStarted implements AgentEvent {
        private String taskId;
        private String agent;        // sql / code / viz / report
        private String description;  // 任务描述
    }

    /** 子任务执行中的进度更新 */
    @Data @NoArgsConstructor @AllArgsConstructor
    class TaskProgress implements AgentEvent {
        private String taskId;
        private String step;         // 当前步骤描述
        private String detail;       // 详细信息（如生成的 SQL、stdout）
    }

    /** 子任务执行完成 */
    @Data @NoArgsConstructor @AllArgsConstructor
    class TaskCompleted implements AgentEvent {
        private String taskId;
        private String agent;
        private long durationMs;     // 耗时
        private String resultSummary; // 结果摘要
    }

    /** 子任务执行失败 */
    @Data @NoArgsConstructor @AllArgsConstructor
    class TaskFailed implements AgentEvent {
        private String taskId;
        private String agent;
        private String error;        // 错误信息
    }

    // ──────────── 汇总阶段 ────────────

    /** 报告流式片段（SSE 逐字推送） */
    @Data @NoArgsConstructor @AllArgsConstructor
    class ReportChunk implements AgentEvent {
        private String chunk;        // 报告文本片段
    }

    /** 图表生成完成，推送 Plotly JSON */
    @Data @NoArgsConstructor @AllArgsConstructor
    class ChartReady implements AgentEvent {
        private String chartId;
        private String title;
        private String chartType;    // bar / line / pie / scatter
        private String plotlyJson;   // Plotly Figure JSON
        private String insight;      // 图表解读文字
    }

    // ──────────── 特殊事件 ────────────

    /** 需求不明确，需要向用户追问 */
    @Data @NoArgsConstructor @AllArgsConstructor
    class ClarificationNeeded implements AgentEvent {
        private String question;     // 追问内容
        private List<String> options; // 可选的分析方向（可选）
    }

    /** 全部分析完成 */
    @Data @NoArgsConstructor @AllArgsConstructor
    class Completed implements AgentEvent {
        private String sessionId;
        private long totalDurationMs;
        private int totalCostCents;
    }

    /** 发生错误 */
    @Data @NoArgsConstructor @AllArgsConstructor
    class Error implements AgentEvent {
        private String message;
        private String code;         // 错误码
        private String traceId;      // 用于排查的跟踪ID
    }
}
