package com.dataagent.core.sse;

import com.dataagent.common.model.AgentEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

import java.util.concurrent.ConcurrentHashMap;

/**
 * SSE 事件发布器 — Agent 执行进度实时推送的核心组件
 * <p>
 * 工作原理：
 * 1. 前端调用 POST /analyze/stream，调用 registerSession() 注册事件流
 * 2. Agent 执行过程中调用 publish() 推送事件
 * 3. 前端通过 EventSource 实时接收事件，更新 UI
 * <p>
 * 使用 Reactor Sinks.Many 做背压控制：
 * - onBackpressureBuffer(100)：最多缓存 100 个事件
 * - 超过则丢弃非关键事件（如 TaskProgress），保留关键事件（TaskCompleted）
 *
 * @see <a href="https://projectreactor.io/docs/core/release/reference/#producing">Reactor Sinks</a>
 */
@Slf4j
@Component
public class SseEventPublisher {

    /** sessionId → 事件池（Sinks.Many 是 Reactive Streams 规范的生产者） */
    private final ConcurrentHashMap<String, Sinks.Many<AgentEvent>> sessions = new ConcurrentHashMap<>();

    /**
     * 为新的 SSE 连接注册事件流
     * <p>
     * 返回的 Flux 可以转换为 ServerSentEvent 推送给前端
     *
     * @param sessionId 会话 ID
     * @return 事件流（Flux）
     */
    public Flux<AgentEvent> registerSession(String sessionId) {
        Sinks.Many<AgentEvent> sink = Sinks.many()
                .multicast()                          // 支持多个订阅者
                .onBackpressureBuffer(100);           // 背压缓冲区 100 个事件

        sessions.put(sessionId, sink);
        log.debug("SSE 会话已注册: sessionId={}", sessionId);
        return sink.asFlux();
    }

    /**
     * 推送事件到指定会话
     * <p>
     * 使用 tryEmitNext 而非 emitNext：
     * - try 版本不阻塞，失败直接返回结果
     * - 适合高频推送场景
     *
     * @param sessionId 目标会话
     * @param event     事件对象
     */
    public void publish(String sessionId, AgentEvent event) {
        Sinks.Many<AgentEvent> sink = sessions.get(sessionId);
        if (sink == null) {
            log.debug("SSE 会话不存在，事件丢弃: sessionId={}", sessionId);
            return;
        }

        Sinks.EmitResult result = sink.tryEmitNext(event);

        if (result.isFailure()) {
            log.warn("SSE 事件推送失败: sessionId={}, result={}, eventType={}",
                    sessionId, result, event.getClass().getSimpleName());

            // 缓冲区满 → 如果是非关键事件，丢弃；关键事件重试一次
            if (result == Sinks.EmitResult.FAIL_OVERFLOW) {
                if (!isCriticalEvent(event)) {
                    log.debug("非关键事件被丢弃: {}", event.getClass().getSimpleName());
                } else {
                    sink.tryEmitNext(event); // 关键事件重试
                }
            }
        }
    }

    /**
     * 向所有活跃会话广播事件（如系统通知）
     */
    public void broadcast(AgentEvent event) {
        sessions.forEach((sessionId, sink) -> {
            Sinks.EmitResult result = sink.tryEmitNext(event);
            if (result.isFailure()) {
                log.debug("广播失败: sessionId={}", sessionId);
            }
        });
    }

    /**
     * 移除会话（SSE 连接断开时调用）
     * <p>
     * 调用 tryEmitComplete 通知订阅者流已结束，
     * 前端 EventSource 会触发 onclose 事件。
     */
    public void removeSession(String sessionId) {
        Sinks.Many<AgentEvent> sink = sessions.remove(sessionId);
        if (sink != null) {
            sink.tryEmitComplete();
            log.debug("SSE 会话已移除: sessionId={}", sessionId);
        }
    }

    /**
     * 获取活跃会话数
     */
    public int getActiveSessionCount() {
        return sessions.size();
    }

    /**
     * 判断是否为关键事件（不能被丢弃）
     * <p>
     * 关键事件：TaskCompleted、TaskFailed、ClarificationNeeded、Completed、Error
     * 非关键事件：TaskProgress（纯进度更新丢了不影响最终结果）
     */
    private boolean isCriticalEvent(AgentEvent event) {
        return event instanceof AgentEvent.TaskCompleted
                || event instanceof AgentEvent.TaskFailed
                || event instanceof AgentEvent.ClarificationNeeded
                || event instanceof AgentEvent.Completed
                || event instanceof AgentEvent.Error;
    }
}
