package com.dataagent.api;

import com.dataagent.core.config.AgentProperties;
import com.dataagent.core.config.BoundaryProperties;
import com.dataagent.core.config.SandboxProperties;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 数据分析 Agent 平台 — 启动入口
 * <p>
 * ┌──────────────────────────────────────────────────────────────┐
 * │  一个面向业务人员的自然语言数据分析平台                      │
 * │  用户输入问题 → Agent自动完成SQL查询/数据处理/图表/报告      │
 * └──────────────────────────────────────────────────────────────┘
 * <p>
 * 技术栈：Java 21 + Spring Boot 3.3 + Spring AI + PostgreSQL + Redis + Docker
 * <p>
 * 启动后访问：
 * - API: http://localhost:8080/api/v1/analyze
 * - 健康检查: http://localhost:8081/actuator/health
 */
@SpringBootApplication
@ComponentScan(basePackages = {
        "com.dataagent.core",
        "com.dataagent.api",
        "com.dataagent.persistence",
        "com.dataagent.observability"
})
@EntityScan(basePackages = "com.dataagent.persistence.entity")
@EnableJpaRepositories(basePackages = "com.dataagent.persistence.repository")
@EnableConfigurationProperties({
        AgentProperties.class,
        SandboxProperties.class,
        BoundaryProperties.class
})
@EnableScheduling
public class DataAgentApplication {

    public static void main(String[] args) {
        SpringApplication.run(DataAgentApplication.class, args);
    }

    /** 系统级健康标志：是否接受新请求（优雅关闭时置 false） */
    @Bean
    public AtomicBoolean acceptingRequests() {
        return new AtomicBoolean(true);
    }

    /**
     * Jackson 全局配置
     * <p>
     * - 注册 JavaTimeModule：正确处理 LocalDateTime/Instant 等时间类型
     * - 不序列化 null 值：节省带宽
     * - 不因未知字段抛异常：向前兼容
     */
    @Bean
    public ObjectMapper objectMapper() {
        return new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .configure(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS, false)
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    }

    /**
     * Virtual Threads 执行器
     * <p>
     * Java 21 的虚拟线程：每个线程只占 ~1KB 内存（传统线程占 ~1MB），
     * 可以放心创建大量线程处理 I/O 密集型任务（LLM 调用、数据库查询）。
     */
    @Bean
    public ExecutorService virtualThreadExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }

    /**
     * TaskExecutor Bean（Spring Boot 自动配置用）
     */
    @Bean
    public java.util.concurrent.Executor taskExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }
}
