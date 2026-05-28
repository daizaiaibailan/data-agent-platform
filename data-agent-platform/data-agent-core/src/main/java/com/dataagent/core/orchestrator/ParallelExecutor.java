package com.dataagent.core.orchestrator;

import com.dataagent.common.model.*;
import com.dataagent.core.agent.Agent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 并行执行器 — 基于 DAG 的并发任务调度引擎
 * <p>
 * 核心算法：拓扑排序 + CompletableFuture 异步编排
 * <p>
 * 执行模型：
 * 1. 构建 DAG（依赖关系图）
 * 2. 找出所有入度为 0 的任务（无依赖，可立即执行）
 * 3. 并发执行这些任务
 * 4. 任务完成后，减少下游任务的入度
 * 5. 重复 2-4，直到所有任务完成
 * <p>
 * 与 LockFreeDagScheduler 的关系：
 * 本类负责高层编排（状态管理、事件发布、异常处理），
 * LockFreeDagScheduler 负责底层调度（入度计算、可运行任务选择）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ParallelExecutor {

    /** Worker Agent 注册表（由 Spring 自动注入所有 Agent 实现类） */
    private final List<Agent> agentList;

    /** 底层 DAG 调度器 */
    private final LockFreeDagScheduler dagScheduler;

    /** SSE 事件发布器 */
    private final com.dataagent.core.sse.SseEventPublisher ssePublisher;

    /** Virtual Threads 执行器：每个任务一个虚拟线程 */
    private final ExecutorService virtualThreads = Executors.newVirtualThreadPerTaskExecutor();

    /** 当前活跃的会话（支持取消） */
    private final Map<String, Boolean> activeSessions = new ConcurrentHashMap<>();

    /**
     * 执行某个会话的所有子任务
     *
     * @param state 包含任务列表的会话状态
     */
    public void executeAll(SupervisorState state) {
        String sessionId = state.getSessionId();
        activeSessions.put(sessionId, true);
        log.info("开始执行任务: sessionId={}, taskCount={}", sessionId, state.getTasks().size());

        try {
            // ── 1. 构建 DAG ──
            dagScheduler.buildDag(state.getTasks());

            // ── 2. 循环调度：每轮找出可执行的任务，并发执行 ──
            executeLoop(state);

        } catch (Exception e) {
            log.error("执行异常: sessionId={}", sessionId, e);
            state.getErrors().add("执行异常: " + e.getMessage());
        } finally {
            activeSessions.remove(sessionId);
        }
    }

    /**
     * 调度循环：找可执行任务 → 并发执行 → 标记完成 → 重复
     */
    private void executeLoop(SupervisorState state) {
        String sessionId = state.getSessionId();
        int maxIterations = 50; // 最多迭代 50 轮，防止死循环
        int iteration = 0;

        while (!dagScheduler.isAllCompleted() && iteration < maxIterations) {
            iteration++;

            // 检查是否被取消
            if (!activeSessions.getOrDefault(sessionId, false)) {
                log.info("会话已取消: sessionId={}", sessionId);
                return;
            }

            // ── 获取当前可执行的任务（入度为 0） ──
            List<SubTask> runnable = dagScheduler.getRunnableTasks();

            if (runnable.isEmpty()) {
                if (dagScheduler.isDeadlocked()) {
                    log.error("检测到任务死锁: sessionId={}", sessionId);
                    throw new RuntimeException("任务依赖死锁，请检查任务拆解逻辑");
                }
                // 没有可执行任务但也没完成 → 可能正在执行中，短暂等待
                try { Thread.sleep(100); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                continue;
            }

            log.debug("第 {} 轮调度: {} 个可执行任务", iteration, runnable.size());

            // ── 并发执行所有可执行任务 ──
            List<CompletableFuture<Void>> futures = new ArrayList<>();
            for (SubTask task : runnable) {
                CompletableFuture<Void> future = CompletableFuture.runAsync(() -> {
                    executeSingle(task, state);
                }, virtualThreads);
                futures.add(future);
            }

            // ── 等待本轮所有任务完成 ──
            try {
                CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]))
                        .get(180, java.util.concurrent.TimeUnit.SECONDS); // 最多等 3 分钟
            } catch (java.util.concurrent.TimeoutException e) {
                log.error("本轮任务执行超时: sessionId={}", sessionId);
                break;
            } catch (Exception e) {
                log.error("任务执行异常: sessionId={}", sessionId, e);
            }
        }

        if (iteration >= maxIterations) {
            log.error("任务调度达到最大迭代次数: sessionId={}", sessionId);
        }
    }

    /**
     * 执行单个子任务
     */
    private void executeSingle(SubTask task, SupervisorState state) {
        String sessionId = state.getSessionId();

        // 标记开始
        task.markStarted();
        ssePublisher.publish(sessionId, new AgentEvent.TaskStarted(
                task.getTaskId(), task.getAgent(), task.getDescription()));

        try {
            // ── 获取对应的 Agent ──
            Agent agent = findAgent(task.getAgent());
            if (agent == null) {
                task.markFailed("未找到 Agent: " + task.getAgent());
                ssePublisher.publish(sessionId, new AgentEvent.TaskFailed(
                        task.getTaskId(), task.getAgent(), "未找到 Agent"));
                return; // finally 会统一调 markCompleted
            }

            // ── 收集前置任务的数据 ──
            Map<String, Object> inputData = new HashMap<>();
            for (String depId : task.getDependsOn()) {
                SubTask depTask = state.getTasks().stream()
                        .filter(t -> t.getTaskId().equals(depId))
                        .findFirst().orElse(null);
                if (depTask != null && depTask.getResult() != null) {
                    inputData.put(depId, depTask.getResult());
                }
            }

            // ── 执行 ──
            Map<String, Object> result = agent.execute(task, inputData);

            // ── 处理结果 ──
            if (isSuccess(result)) {
                task.markCompleted(result);
                state.recordTaskCompletion(task);
                ssePublisher.publish(sessionId, new AgentEvent.TaskCompleted(
                        task.getTaskId(), task.getAgent(),
                        task.getDurationMs(),
                        buildResultSummary(result)));
                log.info("任务完成: taskId={}, agent={}, duration={}ms",
                        task.getTaskId(), task.getAgent(), task.getDurationMs());
            } else {
                String error = result != null ? (String) result.getOrDefault("error", "未知错误") : "结果为空";
                task.markFailed(error);
                ssePublisher.publish(sessionId, new AgentEvent.TaskFailed(
                        task.getTaskId(), task.getAgent(), error));
                log.warn("任务失败: taskId={}, agent={}, error={}",
                        task.getTaskId(), task.getAgent(), error);
            }

        } catch (Exception e) {
            log.error("任务执行异常: taskId={}", task.getTaskId(), e);
            task.markFailed(e.getMessage());
            ssePublisher.publish(sessionId, new AgentEvent.TaskFailed(
                    task.getTaskId(), task.getAgent(), e.getMessage()));
        } finally {
            // 无论成功失败，都标记完成（让下游任务可以继续）
            dagScheduler.markCompleted(task.getTaskId());
        }
    }

    /** 取消会话 */
    public void cancel(String sessionId) {
        activeSessions.put(sessionId, false);
    }

    /** 根据类型查找 Agent */
    private Agent findAgent(String type) {
        return agentList.stream()
                .filter(a -> a.getType().equals(type))
                .findFirst()
                .orElse(null);
    }

    /** 判断执行结果是否成功 */
    private boolean isSuccess(Map<String, Object> result) {
        if (result == null) return false;
        Object success = result.get("success");
        return success instanceof Boolean b && b;
    }

    /** 构建结果摘要 */
    private String buildResultSummary(Map<String, Object> result) {
        if (result == null) return "结果为空";
        Object rowCount = result.get("rowCount");
        if (rowCount != null) {
            return "返回 " + rowCount + " 行数据";
        }
        return "执行完成";
    }
}
