package com.dataagent.api.controller;

import com.dataagent.common.model.AnalysisRequest;
import com.dataagent.common.model.AnalysisResponse;
import com.dataagent.common.model.AgentEvent;
import com.dataagent.common.model.SupervisorState;
import com.dataagent.core.orchestrator.SupervisorAgent;
import com.dataagent.core.sse.SseEventPublisher;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 分析控制器 — 系统的 API 入口
 * <p>
 * 提供两种分析模式：
 * 1. POST /api/v1/analyze — 同步模式（等待完成后返回）
 * 2. POST /api/v1/analyze/stream — SSE 流式模式（实时推送进度）
 */
@Slf4j
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class AnalysisController {

    private final SupervisorAgent supervisor;
    private final SseEventPublisher ssePublisher;
    private final AtomicBoolean acceptingRequests;

    /**
     * 同步分析 — 等待全部完成后返回结果
     * <p>
     * 适合：
     * - 短查询（< 15 秒）
     * - 后端调用（非浏览器环境）
     * - 需要一次性拿到完整结果的场景
     * <p>
     * 超时设置：120 秒
     */
    @PostMapping("/analyze")
    public Mono<ResponseEntity<AnalysisResponse>> analyze(@Valid @RequestBody AnalysisRequest request) {
        // ── 系统容量检查 ──
        if (!acceptingRequests.get()) {
            return Mono.just(ResponseEntity.status(503).body(
                    AnalysisResponse.builder()
                            .status("system_busy")
                            .answer("系统维护中，暂时无法处理请求，请稍后再试")
                            .build()
            ));
        }

        String sessionId = request.sessionId() != null && !request.sessionId().isBlank()
                ? request.sessionId()
                : UUID.randomUUID().toString();

        return Mono.fromCallable(() -> {
                    // 在 Virtual Thread 中执行分析
                    SupervisorState state = supervisor.analyze(sessionId, request.query(), request.userId());

                    AnalysisResponse response = AnalysisResponse.builder()
                            .sessionId(sessionId)
                            .status(state.isNeedsClarification() ? "clarification_needed" :
                                    state.isComplete() ? "completed" : "failed")
                            .clarificationQuestion(state.getClarificationQuestion())
                            .answer(state.getFinalResponse())
                            .executionSteps(state.getExecutionSteps())
                            .charts(null) // TODO: 从 state 提取图表
                            .build();

                    return ResponseEntity.ok(response);
                })
                .timeout(Duration.ofSeconds(120))
                .onErrorResume(e -> {
                    log.error("分析失败: sessionId={}, error={}", sessionId, e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError().body(
                            AnalysisResponse.builder()
                                    .sessionId(sessionId)
                                    .status("error")
                                    .answer("分析过程中出现错误: " + e.getMessage())
                                    .build()
                    ));
                });
    }

    /**
     * SSE 流式分析 — 实时推送 Agent 执行进度
     * <p>
     * 适合：
     * - 浏览器前端（实时展示进度）
     * - 长时间分析（> 15 秒）
     * - 需要展示"思考过程"的产品场景
     * <p>
     * 事件类型：planning_started → task_started → task_completed → ... → completed
     */
    @PostMapping(value = "/analyze/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @SuppressWarnings("unchecked")
    public Flux<ServerSentEvent<Object>> analyzeStream(@Valid @RequestBody AnalysisRequest request) {

        String sessionId = request.sessionId() != null && !request.sessionId().isBlank()
                ? request.sessionId()
                : UUID.randomUUID().toString();

        // ── 注册 SSE 事件流（前端通过 EventSource 连接） ──
        Flux<AgentEvent> eventFlux = ssePublisher.registerSession(sessionId);

        // ── 在后台线程启动分析 ──
        Thread.startVirtualThread(() -> {
            try {
                supervisor.analyze(sessionId, request.query(), request.userId());
            } catch (Exception e) {
                log.error("流式分析失败: sessionId={}", sessionId, e);
                ssePublisher.publish(sessionId,
                        new AgentEvent.Error(e.getMessage(), "ANALYSIS_FAILED", UUID.randomUUID().toString().substring(0, 8)));
            }
        });

        // ── 将事件流转换为 SSE 格式 ──
        return eventFlux
                .map(event -> ServerSentEvent.builder()
                        .event(event.getClass().getSimpleName().replace("AgentEvent$", ""))
                        .data(event)
                        .build())
                .timeout(Duration.ofMinutes(5))
                .doOnCancel(() -> {
                    log.info("客户端断开 SSE 连接: sessionId={}", sessionId);
                    supervisor.cancel(sessionId);
                    ssePublisher.removeSession(sessionId);
                })
                .doOnTerminate(() -> ssePublisher.removeSession(sessionId));
    }

    /**
     * 健康检查端点
     */
    @GetMapping("/health")
    public Mono<Map<String, Object>> health() {
        return Mono.just(Map.of(
                "status", acceptingRequests.get() ? "UP" : "MAINTENANCE",
                "timestamp", java.time.Instant.now().toString()
        ));
    }
}
