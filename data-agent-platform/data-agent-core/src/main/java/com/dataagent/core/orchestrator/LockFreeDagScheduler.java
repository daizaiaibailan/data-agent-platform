package com.dataagent.core.orchestrator;

import com.dataagent.common.model.SubTask;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 无锁 DAG 调度器 — 基于 Atomic 和 ConcurrentHashMap 的高性能调度
 * <p>
 * 核心数据结构：
 * - adjacencyList: 邻接表，表达 "A 完成后，哪些任务可以继续"
 * - inDegree: 每个任务的入度（还剩多少前置任务未完成）
 * - taskMap: 任务ID → 任务对象
 * <p>
 * 调度策略：
 * 1. 找出 inDegree=0 的任务（无前置依赖），可立即并发执行
 * 2. 任务完成后，遍历其 adjacencyList，将下游任务的 inDegree 减 1
 * 3. 重复，直到所有任务完成
 * <p>
 * 为什么用"无锁"设计？
 * - 使用 AtomicInteger 做入度计数，避免 synchronized 阻塞
 * - 减少锁竞争，提高并发吞吐量
 */
@Slf4j
@Component
public class LockFreeDagScheduler {

    /** 任务ID → 任务对象 */
    private final Map<String, SubTask> taskMap = new ConcurrentHashMap<>();

    /** 邻接表：A → [B, C] 表示 A 完成后 B、C 可以继续 */
    private final Map<String, List<String>> adjacencyList = new ConcurrentHashMap<>();

    /** 入度表：每个任务还剩多少前置依赖未完成 */
    private final Map<String, AtomicInteger> inDegree = new ConcurrentHashMap<>();

    /** 已完成计数 */
    private final AtomicInteger completedCount = new AtomicInteger(0);

    /** 总任务数 */
    private int totalTasks;

    /**
     * 从任务列表构建 DAG
     *
     * @param tasks 所有子任务（包含依赖关系）
     */
    public void buildDag(List<SubTask> tasks) {
        clear();
        this.totalTasks = tasks.size();

        // 注册所有节点
        for (SubTask task : tasks) {
            taskMap.put(task.getTaskId(), task);
            inDegree.put(task.getTaskId(), new AtomicInteger(0));
            adjacencyList.put(task.getTaskId(), new ArrayList<>());
        }

        // 构建依赖关系
        for (SubTask task : tasks) {
            for (String depId : task.getDependsOn()) {
                // depId → task.getTaskId() （前置完成 → 下游可以开始）
                adjacencyList.get(depId).add(task.getTaskId());
                // 下游任务的入度 +1
                inDegree.get(task.getTaskId()).incrementAndGet();
            }
        }

        log.debug("DAG 构建完成: {} 个任务", tasks.size());
    }

    /**
     * 获取当前可以并发执行的任务（入度为 0 且未完成）
     *
     * @return 可执行的任务列表（空列表表示无可用任务）
     */
    public List<SubTask> getRunnableTasks() {
        return inDegree.entrySet().stream()
                .filter(e -> e.getValue().get() == 0)
                .map(e -> taskMap.get(e.getKey()))
                .filter(Objects::nonNull)
                .filter(t -> t.getStatus() == com.dataagent.common.model.TaskStatus.PENDING)
                .toList();
    }

    /**
     * 标记任务完成，减少下游任务的入度
     *
     * @param taskId 完成的任务 ID
     */
    public void markCompleted(String taskId) {
        completedCount.incrementAndGet();

        // 减少该任务的下游任务的入度
        List<String> dependents = adjacencyList.get(taskId);
        if (dependents != null) {
            for (String dependentId : dependents) {
                AtomicInteger degree = inDegree.get(dependentId);
                if (degree != null) {
                    degree.decrementAndGet();
                }
            }
        }

        log.debug("任务完成: taskId={}, 进度: {}/{}", taskId, completedCount.get(), totalTasks);
    }

    /**
     * 所有任务是否全部完成？
     */
    public boolean isAllCompleted() {
        return completedCount.get() >= totalTasks;
    }

    /**
     * 检测死锁：有未完成任务但没有可调度任务
     */
    public boolean isDeadlocked() {
        return !isAllCompleted() && getRunnableTasks().isEmpty();
    }

    /**
     * 获取完成进度
     */
    public String getProgress() {
        return completedCount.get() + "/" + totalTasks;
    }

    /** 清空状态 */
    public void clear() {
        taskMap.clear();
        adjacencyList.clear();
        inDegree.clear();
        completedCount.set(0);
        totalTasks = 0;
    }
}
