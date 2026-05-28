package com.dataagent.common.exception;

/**
 * 限流异常 — 触发频率限制
 * <p>
 * HTTP 状态码：429 Too Many Requests
 */
public class RateLimitException extends AgentExecutionException {
    public RateLimitException(String message) {
        super("RATE_LIMITED", message);
    }
}
