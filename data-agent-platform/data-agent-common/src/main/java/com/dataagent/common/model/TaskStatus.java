package com.dataagent.common.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * 子任务状态枚举
 * <p>
 * 整个生命周期的流转路径：
 * PENDING → RUNNING → COMPLETED（正常结束）
 * PENDING → RUNNING → FAILED（执行失败）
 * PENDING → CANCELLED（被取消）
 */
public enum TaskStatus {

    /** 等待执行：任务已创建但依赖未满足或调度未开始 */
    PENDING("pending"),

    /** 正在执行：Agent 正在处理该任务 */
    RUNNING("running"),

    /** 执行成功：任务正常完成，产出可用 */
    COMPLETED("completed"),

    /** 执行失败：任务异常终止，需检查 error 字段 */
    FAILED("failed"),

    /** 已取消：用户取消或系统超时取消 */
    CANCELLED("cancelled");

    private final String value;

    TaskStatus(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static TaskStatus fromValue(String value) {
        for (TaskStatus status : values()) {
            if (status.value.equalsIgnoreCase(value)) {
                return status;
            }
        }
        throw new IllegalArgumentException("未知的任务状态: " + value);
    }

    /**
     * 判断是否为终态（不会再变化的状态）
     */
    public boolean isTerminal() {
        return this == COMPLETED || this == FAILED || this == CANCELLED;
    }
}
