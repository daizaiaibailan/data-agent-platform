package com.dataagent.common.exception;

/**
 * 安全违规异常 — 检测到危险的 SQL 操作或代码注入
 * <p>
 * HTTP 状态码：403 Forbidden
 */
public class SecurityViolationException extends AgentExecutionException {

    public SecurityViolationException(String message) {
        super("SECURITY_VIOLATION", message);
    }

    public SecurityViolationException(String message, Throwable cause) {
        super("SECURITY_VIOLATION", message, cause);
    }
}
