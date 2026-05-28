package com.dataagent.core.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Agent 运行参数配置
 * <p>
 * 所有可调参数集中于此，生产环境可通过环境变量覆盖。
 */
@ConfigurationProperties(prefix = "agent")
public record AgentProperties(

        /** 单任务最大重试次数（例如 SQL 语法错误自动修复） */
        @DefaultValue("3") int maxRetries,

        /** 单任务中最大工具调用次数（防止 LLM 死循环调用工具） */
        @DefaultValue("10") int maxToolCalls,

        /** 单任务 Prompt Token 预算（超过则截断） */
        @DefaultValue("5000") int tokenBudget,

        /** SQL 查询默认 LIMIT 行数 */
        @DefaultValue("100") int defaultLimit,

        /** SQL 查询返回最大行数（超过自动摘要） */
        @DefaultValue("10000") int maxResultRows,

        /** SQL 单次查询超时（秒） */
        @DefaultValue("30") int queryTimeoutSeconds,

        /** 查询结果缓存 TTL（分钟） */
        @DefaultValue("5") int cacheTtlMinutes,

        /** 最大并发分析会话数（超过则排队） */
        @DefaultValue("10") int maxConcurrentSessions,

        /** 会话超时时间（分钟，超时未完成则强制终止） */
        @DefaultValue("5") int sessionTimeoutMinutes
) {}
