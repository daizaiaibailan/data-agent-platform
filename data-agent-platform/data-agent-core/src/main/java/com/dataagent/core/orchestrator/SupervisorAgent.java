package com.dataagent.core.orchestrator;

import com.dataagent.common.model.*;
import com.dataagent.core.orchestrator.ClarifyNode.ClarifyResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Supervisor Agent — 编排总控，整个系统的"大脑"
 * <p>
 * 职责：
 * 1. 接收用户查询，协调整个分析流程
 * 2. 管理会话状态（SupervisorState）
 * 3. 发布 SSE 事件给前端
 * <p>
 * 流程：
 * <pre>
 *   用户查询 → clarify(需求澄清)
 *            → plan(任务拆解)
 *            → executeAll(并发调度)
 *            → merge(汇总报告)
 *            → (SSE流式推送给前端)
 * </pre>
 * <p>
 * 为什么叫 Supervisor？
 * 借鉴 Agent 设计模式中的 Supervisor-Worker 模式：
 * Supervisor 负责宏观决策和调度，不干具体的活；
 * Worker（SQL/Code/Viz Agent）负责执行具体任务。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SupervisorAgent {

    /** JSON 序列化 */
    private final ObjectMapper objectMapper;

    /** 任务拆解器：自然语言 → TaskDAG */
    private final TaskPlanner planner;

    /** 需求澄清器：判断是否需要追问 */
    private final ClarifyNode clarifyNode;

    /** 并发执行器：按 DAG 拓扑顺序并发调度 */
    private final ParallelExecutor executor;

    /** 结果汇总器：多 Agent 结果 → 最终报告 */
    private final ResultMerger merger;

    /** SSE 事件发布器：实时推送进度给前端 */
    private final com.dataagent.core.sse.SseEventPublisher ssePublisher;

    /**
     * 同步分析（等待全部完成后返回）
     * <p>
     * 适用场景：短查询（< 15 秒），前端轮询或短连接
     */
    public SupervisorState analyze(String sessionId, String query, String userId) {
        // 创建或恢复会话状态
        SupervisorState state = SupervisorState.create(sessionId, query, userId);

        // ── 阶段1：需求澄清 ──
        ClarifyResult result = clarifyNode.check(query);
        if (result.needsClarification()) {
            state.setNeedsClarification(true);
            state.setClarificationQuestion(result.question());
            state.markComplete();
            ssePublisher.publish(sessionId, new AgentEvent.ClarificationNeeded(result.question(), result.options()));
            return state;
        }

        // ── 阶段2：任务规划 ──
        ssePublisher.publish(sessionId, new AgentEvent.PlanningStarted(sessionId, query));
        List<SubTask> tasks = planner.plan(query);
        state.setTasks(tasks);
        ssePublisher.publish(sessionId, new AgentEvent.PlanningCompleted(tasks.size(), toTaskSummary(tasks)));

        // ── 阶段3：并发执行 ──
        executor.executeAll(state);

        // ── 3.5：推送图表到前端 ──
        for (SubTask task : state.getCompletedTasks()) {
            if ("viz".equals(task.getAgent()) && task.getResult() != null) {
                Map<String, Object> r = task.getResult();
                try {
                    String chartJson = objectMapper.writeValueAsString(r.get("data"));
                    ssePublisher.publish(sessionId, new AgentEvent.ChartReady(
                        task.getTaskId(),
                        (String) r.getOrDefault("title", "图表"),
                        (String) r.getOrDefault("chart_type", "bar"),
                        chartJson,
                        null
                    ));
                } catch (Exception ignored) {
                    log.warn("图表JSON序列化失败: taskId={}", task.getTaskId());
                }
            }
        }

        // ── 阶段4：汇总报告 ──
        String report = merger.merge(state);
        state.setFinalResponse(report);

        // 通过 SSE 推送报告内容到前端
        ssePublisher.publish(sessionId, new AgentEvent.ReportChunk(report));

        state.markComplete();

        // ── 阶段5：推送完成事件 ──
        ssePublisher.publish(sessionId, new AgentEvent.Completed(
                sessionId,
                state.getTotalDurationMs(),
                state.getTotalCostCents()
        ));

        log.info("分析完成: sessionId={}, tasks={}, duration={}ms, cost={}cents",
                sessionId, tasks.size(), state.getTotalDurationMs(), state.getTotalCostCents());
        return state;
    }

    /**
     * 取消正在进行的分析
     */
    public void cancel(String sessionId) {
        executor.cancel(sessionId);
        log.info("已取消分析: sessionId={}", sessionId);
    }

    /** 将任务列表转为前端可展示的摘要 */
    private List<Map<String, Object>> toTaskSummary(List<SubTask> tasks) {
        return tasks.stream()
                .map(t -> Map.<String, Object>of(
                        "taskId", t.getTaskId(),
                        "agent", t.getAgent(),
                        "description", t.getDescription(),
                        "dependsOn", t.getDependsOn()
                ))
                .collect(Collectors.toList());
    }
}
