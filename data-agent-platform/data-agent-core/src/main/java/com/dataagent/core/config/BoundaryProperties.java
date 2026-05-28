package com.dataagent.core.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 系统边界超时配置 — 每个边界都有独立的超时时间
 * <p>
 * 为什么每个边界需要独立的超时？
 * 不同操作的最长执行时间差异巨大：
 * - LLM 单次调用：通常 3-10s，最长 60s
 * - SQL 查询：通常 0.1-2s，最长 30s
 * - 沙箱执行：Python 代码可能跑 30-60s，最长 120s
 * - HTTP 请求整体：不能超过 120s（网关/Nginx 限制）
 * <p>
 * 配置外部化：application.yml 中可覆盖，不同环境配不同值。
 */
@ConfigurationProperties(prefix = "boundary.timeouts")
public record BoundaryProperties(

        /** 单个 HTTP 请求的最大处理时间（秒） */
        @DefaultValue("120") int httpRequestSeconds,

        /** 单次 LLM API 调用的超时（秒） */
        @DefaultValue("60") int llmSingleCallSeconds,

        /** 单个任务中所有 LLM 调用的总超时（秒） */
        @DefaultValue("180") int llmTotalPerTaskSeconds,

        /** 单次 SQL 查询超时（秒） */
        @DefaultValue("30") int sqlQuerySeconds,

        /** 单个任务所有 SQL 查询的总超时（秒） */
        @DefaultValue("60") int sqlTotalPerTaskSeconds,

        /** 沙箱代码执行超时（秒） */
        @DefaultValue("120") int sandboxExecutionSeconds,

        /** 沙箱容器启动超时（秒） */
        @DefaultValue("15") int sandboxStartupSeconds,

        /** Redis 单次操作超时（秒） */
        @DefaultValue("3") int redisOperationSeconds,

        /** 外部依赖健康检查超时（秒） */
        @DefaultValue("5") int dependencyHealthSeconds,

        /** 用户排队等待的最大时间（秒） */
        @DefaultValue("30") int userQueueWaitSeconds,

        /** 整个分析会话的总超时（秒） */
        @DefaultValue("180") int totalSessionSeconds
) {}
