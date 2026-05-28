package com.dataagent.common.exception;

/**
 * Agent 执行异常 — 所有 Agent 异常的基类
 * <p>
 * 子类分别对应不同的失败场景，GlobalExceptionHandler 根据类型返回不同的 HTTP 状态码。
 */
public class AgentExecutionException extends RuntimeException {

    /** 错误码，方便前端做多语言映射 */
    private final String errorCode;

    public AgentExecutionException(String errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public AgentExecutionException(String errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }

    public String getErrorCode() {
        return errorCode;
    }
}
