package com.dataagent.observability;

import io.micrometer.core.instrument.*;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Agent 业务指标收集器 — 基于 Micrometer / Prometheus
 * <p>
 * 暴露给 Prometheus 的核心指标：
 * 
 *   agent_analysis_requests_total         总请求数
 *   agent_analysis_successes_total        成功分析数
 *   agent_analysis_failures_total         失败分析数（按原因分类）
 *   agent_analysis_latency_seconds       端到端延迟分布（P50/P95/P99）
 *   agent_llm_call_latency_seconds       LLM单次调用延迟分布
 *   agent_sql_execution_latency_seconds  SQL执行延迟分布
 *   agent_cost_total_cents               总API花费（美分）
 *   agent_security_blocks_total          安全拦截次数
 *   agent_active_sessions                活跃会话数
 *   agent_docker_available               Docker Daemon 可用性（0/1）
 * <p>
 * Prometheus 抓取路径：GET /actuator/prometheus
 * Grafana Dashboard 直接查询这些指标。
 */
@Slf4j
@Component
public class AgentMetrics {

    private final MeterRegistry registry;

    // ──── 计数器（只增不减） ────

    /** 总分析请求数 */
    private final Counter analysisRequests;

    /** 分析成功次数 */
    private final Counter analysisSuccesses;

    /** 分析失败次数（按失败原因分类） */
    private final Counter analysisFailuresLlm;
    private final Counter analysisFailuresSql;
    private final Counter analysisFailuresTimeout;
    private final Counter analysisFailuresOther;

    /** 安全拦截次数 */
    private final Counter securityBlocks;

    /** SQL注入尝试次数（被拦截的） */
    private final Counter injectionAttempts;

    // ──── 直方图/摘要（分位数统计） ────

    /** 端到端分析延迟分布 */
    private final Timer analysisLatency;

    /** LLM 单次调用延迟分布 */
    private final Timer llmCallLatency;

    /** SQL 执行延迟分布 */
    private final Timer sqlExecutionLatency;

    /** 沙箱执行延迟分布 */
    private final Timer sandboxLatency;

    // ──── 计量（可增可减） ────

    /** 当前活跃会话数 */
    private final AtomicInteger activeSessions;

    // ──── 累计计数器 ────

    /** 总 API 花费（美分） */
    private final Counter totalCostCents;

    /** 总消耗 Token 数 */
    private final Counter totalPromptTokens;
    private final Counter totalCompletionTokens;

    public AgentMetrics(MeterRegistry registry) {
        this.registry = registry;

        // 请求计数器
        this.analysisRequests = Counter.builder("agent.analysis.requests")
                .description("总分析请求数")
                .register(registry);

        this.analysisSuccesses = Counter.builder("agent.analysis.successes")
                .description("成功完成的分析数")
                .register(registry);

        this.analysisFailuresLlm = Counter.builder("agent.analysis.failures")
                .description("LLM调用失败的分析数")
                .tag("reason", "llm_error")
                .register(registry);

        this.analysisFailuresSql = Counter.builder("agent.analysis.failures")
                .description("SQL执行失败的分析数")
                .tag("reason", "sql_error")
                .register(registry);

        this.analysisFailuresTimeout = Counter.builder("agent.analysis.failures")
                .description("超时失败的分析数")
                .tag("reason", "timeout")
                .register(registry);

        this.analysisFailuresOther = Counter.builder("agent.analysis.failures")
                .description("其他原因失败的分析数")
                .tag("reason", "other")
                .register(registry);

        // 安全计数器
        this.securityBlocks = Counter.builder("agent.security.blocks")
                .description("安全策略拦截次数")
                .register(registry);

        this.injectionAttempts = Counter.builder("agent.security.injection_attempts")
                .description("疑似注入攻击次数")
                .register(registry);

        // 延迟直方图（自动计算 P50/P75/P95/P99）
        this.analysisLatency = Timer.builder("agent.analysis.latency")
                .description("端到端分析延迟")
                .publishPercentiles(0.5, 0.75, 0.95, 0.99)
                .publishPercentileHistogram(true)
                .minimumExpectedValue(Duration.ofMillis(100))
                .maximumExpectedValue(Duration.ofMinutes(5))
                .register(registry);

        this.llmCallLatency = Timer.builder("agent.llm.call.latency")
                .description("LLM单次调用延迟")
                .publishPercentiles(0.5, 0.95, 0.99)
                .register(registry);

        this.sqlExecutionLatency = Timer.builder("agent.sql.execution.latency")
                .description("SQL执行延迟")
                .publishPercentiles(0.5, 0.95, 0.99)
                .register(registry);

        this.sandboxLatency = Timer.builder("agent.sandbox.latency")
                .description("沙箱执行延迟")
                .publishPercentiles(0.5, 0.95, 0.99)
                .register(registry);

        // 活跃会话计量
        this.activeSessions = registry.gauge("agent.active_sessions",
                new AtomicInteger(0));

        // 成本累计
        this.totalCostCents = Counter.builder("agent.cost.total_cents")
                .description("总API花费（美分）")
                .register(registry);

        this.totalPromptTokens = Counter.builder("agent.tokens.prompt")
                .description("总Prompt Token数")
                .register(registry);

        this.totalCompletionTokens = Counter.builder("agent.tokens.completion")
                .description("总生成Token数")
                .register(registry);
    }

    /**
     * 记录一次完整的分析（成功/失败 + 延迟 + 成本）
     */
    public void recordAnalysis(Duration duration, boolean success, int costCents, String failureReason) {
        analysisRequests.increment();
        analysisLatency.record(duration);
        totalCostCents.increment(costCents);

        if (success) {
            analysisSuccesses.increment();
        } else {
            switch (failureReason != null ? failureReason : "other") {
                case "llm_error" -> analysisFailuresLlm.increment();
                case "sql_error" -> analysisFailuresSql.increment();
                case "timeout" -> analysisFailuresTimeout.increment();
                default -> analysisFailuresOther.increment();
            }
        }
    }

    /** 记录 LLM 单次调用 */
    public void recordLlmCall(String model, Duration latency, int promptTokens,
                               int completionTokens, int costCents, boolean success) {
        llmCallLatency.record(latency);
        totalPromptTokens.increment(promptTokens);
        totalCompletionTokens.increment(completionTokens);

        // 也可以按模型记录（用于对比不同模型的性能）
        Timer.builder("agent.llm.call.latency")
                .tag("model", model)
                .register(registry)
                .record(latency);
    }

    /** 记录 SQL 执行 */
    public void recordSqlExecution(Duration duration, boolean success) {
        sqlExecutionLatency.record(duration);
    }

    /** 记录沙箱执行 */
    public void recordSandboxExecution(Duration duration) {
        sandboxLatency.record(duration);
    }

    /** 记录安全拦截事件 */
    public void recordSecurityBlock(String type) {
        securityBlocks.increment();
        if ("injection".equals(type)) {
            injectionAttempts.increment();
        }
        log.warn("安全拦截事件: type={}", type);
    }

    /** 更新活跃会话数 */
    public void incrementActiveSessions() {
        if (activeSessions != null) activeSessions.incrementAndGet();
    }

    public void decrementActiveSessions() {
        if (activeSessions != null) activeSessions.decrementAndGet();
    }
}
