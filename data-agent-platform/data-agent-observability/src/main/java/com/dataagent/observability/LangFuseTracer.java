package com.dataagent.observability;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * LangFuse 追踪器 — Agent 执行全链路追踪
 * <p>
 * 设计原则：
 * 1. 追踪失败不应影响主流程（catch所有异常）
 * 2. LangFuse 不可用时降级为本地日志（恢复后可重放）
 * 3. 每个 Trace 关联 sessionId，方便排查一个用户的完整执行链
 * <p>
 * 追踪层级：
 * <pre>
 * Trace: session_abc123
 * ├── Observation: clarify_node (latency: 1.2s)
 * ├── Observation: plan_node (latency: 2.1s)
 * ├── Span: task_1 (sql_agent)
 * │   ├── Generation: LLM调用 → 生成SQL
 * │   │   model: gpt-4o, tokens: {prompt:450, completion:120}, cost: $0.003
 * │   ├── Span: get_table_schema (tool)
 * │   └── Span: execute_sql (tool, latency: 0.8s)
 * ├── Span: task_2 (code_agent)
 * │   ├── Generation: LLM调用 → 生成Python
 * │   └── Span: sandbox_execute (latency: 5.2s)
 * └── Observation: merge_node (latency: 3.0s)
 * </pre>
 * <p>
 * 注意：当前是简化版实现，使用本地日志作为 LangFuse 的降级方案。
 * 生产环境应接入 LangFuse Java SDK 实现真正的分布式追踪。
 */
@Slf4j
@Component
public class LangFuseTracer {

    private final ObjectMapper objectMapper;

    /** LangFuse 服务地址 */
    @Value("${langfuse.host:http://localhost:3001}")
    private String langfuseHost;

    /** 降级日志文件路径 */
    private final Path fallbackLogPath;

    /** 当前活跃的 Trace（sessionId → traceId） */
    private final Map<String, String> activeTraces = new java.util.concurrent.ConcurrentHashMap<>();

    public LangFuseTracer(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        this.fallbackLogPath = Path.of("logs", "langfuse-fallback.jsonl");
    }

    @PostConstruct
    void init() {
        try {
            Files.createDirectories(fallbackLogPath.getParent());
        } catch (IOException e) {
            log.error("创建LangFuse降级日志目录失败", e);
        }
        log.info("LangFuse追踪器初始化完成。服务地址: {}, 降级日志: {}", langfuseHost, fallbackLogPath);
    }

    /**
     * 开始一个 Trace（会话级别）
     */
    public void startTrace(String sessionId, String userId, String query) {
        String traceId = UUID.randomUUID().toString();
        activeTraces.put(sessionId, traceId);

        Map<String, Object> trace = new LinkedHashMap<>();
        trace.put("event", "trace_start");
        trace.put("trace_id", traceId);
        trace.put("session_id", sessionId);
        trace.put("user_id", userId);
        trace.put("query", truncate(query, 500));
        trace.put("timestamp", Instant.now().toString());

        sendOrFallback(trace);
    }

    /**
     * 记录一个 LLM Generation（每次 LLM 调用）
     */
    public void recordLlmGeneration(String sessionId, String taskId, String agentType,
                                     String model, int promptTokens, int completionTokens,
                                     int latencyMs, int costCents, boolean success, String error) {
        Map<String, Object> gen = new LinkedHashMap<>();
        gen.put("event", "llm_generation");
        gen.put("trace_id", activeTraces.get(sessionId));
        gen.put("session_id", sessionId);
        gen.put("task_id", taskId);
        gen.put("agent_type", agentType);
        gen.put("model", model);
        gen.put("prompt_tokens", promptTokens);
        gen.put("completion_tokens", completionTokens);
        gen.put("total_tokens", promptTokens + completionTokens);
        gen.put("latency_ms", latencyMs);
        gen.put("cost_cents", costCents);
        gen.put("success", success);
        if (error != null) gen.put("error", truncate(error, 200));
        gen.put("timestamp", Instant.now().toString());

        sendOrFallback(gen);
    }

    /**
     * 记录一个工具调用（SQL执行、沙箱执行等）
     */
    public void recordToolCall(String sessionId, String taskId, String toolName,
                                int latencyMs, boolean success, String error) {
        Map<String, Object> tool = new LinkedHashMap<>();
        tool.put("event", "tool_call");
        tool.put("trace_id", activeTraces.get(sessionId));
        tool.put("session_id", sessionId);
        tool.put("task_id", taskId);
        tool.put("tool_name", toolName);
        tool.put("latency_ms", latencyMs);
        tool.put("success", success);
        if (error != null) tool.put("error", truncate(error, 200));
        tool.put("timestamp", Instant.now().toString());

        sendOrFallback(tool);
    }

    /**
     * 结束一个 Trace
     */
    public void endTrace(String sessionId, long totalDurationMs, int totalCostCents,
                          int taskCount, boolean success) {
        String traceId = activeTraces.remove(sessionId);
        if (traceId == null) return;

        Map<String, Object> trace = new LinkedHashMap<>();
        trace.put("event", "trace_end");
        trace.put("trace_id", traceId);
        trace.put("session_id", sessionId);
        trace.put("total_duration_ms", totalDurationMs);
        trace.put("total_cost_cents", totalCostCents);
        trace.put("task_count", taskCount);
        trace.put("success", success);
        trace.put("timestamp", Instant.now().toString());

        sendOrFallback(trace);
    }

    /**
     * 尝试发送到 LangFuse，失败则写入本地降级日志
     */
    private void sendOrFallback(Map<String, Object> event) {
        try {
            // TODO: 接入 LangFuse Java SDK 发送
            // 当前为简化实现：直接写入 JSON Lines 降级日志
            if (langfuseHost == null || langfuseHost.isBlank()) {
                writeFallback(event);
                return;
            }
            // langfuseClient.trace(event);
        } catch (Exception e) {
            // 追踪失败不应影响主流程
            log.debug("LangFuse 发送失败，写入降级日志: {}", e.getMessage());
            writeFallback(event);
        }
    }

    /**
     * 写入本地降级日志（JSON Lines 格式，一行一条记录）
     */
    private synchronized void writeFallback(Map<String, Object> event) {
        try (BufferedWriter writer = Files.newBufferedWriter(
                fallbackLogPath,
                StandardOpenOption.CREATE,
                StandardOpenOption.APPEND)) {
            writer.write(objectMapper.writeValueAsString(event));
            writer.newLine();
        } catch (IOException e) {
            log.error("写入LangFuse降级日志失败", e);
        }
    }

    /** 截断过长字符串 */
    private String truncate(String s, int maxLen) {
        if (s == null) return null;
        return s.length() <= maxLen ? s : s.substring(0, maxLen) + "...";
    }

    @PreDestroy
    void shutdown() {
        log.info("LangFuse追踪器关闭。降级日志路径: {}", fallbackLogPath.toAbsolutePath());
    }
}
