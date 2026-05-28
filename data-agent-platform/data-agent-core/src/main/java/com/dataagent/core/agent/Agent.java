package com.dataagent.core.agent;

import com.dataagent.common.model.SubTask;

import java.util.Map;

/**
 * Agent 统一接口 — 所有专项 Agent 必须实现
 * <p>
 * 设计原则：
 * 1. 单一职责：每个 Agent 只做一类事（查询/计算/可视化/报告）
 * 2. 无状态：Agent 不应持有跨任务的状态，所有状态通过 SupervisorState 管理
 * 3. 幂等性：同一个任务执行多次应产生相同结果（或至少不产生副作用）
 * 4. 容错性：错误不应崩溃，应返回包含错误信息的 Map
 * <p>
 * 返回值规范：
 * <pre>
 * {
 *   "success": true/false,   // 是否执行成功
 *   "data": ...,             // 成功时的产出数据
 *   "error": "..."           // 失败时的错误信息
 * }
 * </pre>
 */
public interface Agent {

    /**
     * 返回 Agent 类型标识
     * @return "sql" / "code" / "viz" / "report"
     */
    String getType();

    /**
     * 执行任务
     *
     * @param task      子任务定义（包含描述、依赖等）
     * @param inputData 前置任务产出的数据（taskId → 数据），无前置则为空 Map
     * @return 执行结果，必须包含 "success" 字段
     */
    Map<String, Object> execute(SubTask task, Map<String, Object> inputData);
}
