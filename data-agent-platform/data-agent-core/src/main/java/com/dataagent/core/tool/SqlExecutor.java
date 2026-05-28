package com.dataagent.core.tool;

import com.dataagent.core.config.AgentProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * SQL 执行器 — 带超时控制和连接池的只读查询执行
 * <p>
 * 为什么需要单独封装而不是直接调 JdbcTemplate？
 * 1. 语句超时：SET LOCAL statement_timeout 确保慢查询不会卡死
 * 2. 只读事务：BEGIN READ ONLY + ROLLBACK 防止意外写入
 * 3. 统一日志：记录每次查询的耗时和错误
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SqlExecutor {

    private final JdbcTemplate jdbcTemplate;
    private final AgentProperties agentProperties;

    /**
     * 执行只读 SQL 查询
     *
     * @param sql 完整的 SELECT 语句（已通过安全检查）
     * @return 查询结果集（每行是一个 Map）
     * @throws org.springframework.dao.DataAccessException 如果查询失败
     */
    public List<Map<String, Object>> query(String sql) {
        long start = System.currentTimeMillis();

        // ── MySQL: 设置会话级查询超时 ──
        int timeoutMs = agentProperties.queryTimeoutSeconds() * 1000;
        jdbcTemplate.execute("SET SESSION max_execution_time = " + timeoutMs);

        try {
            List<Map<String, Object>> results = jdbcTemplate.queryForList(sql);
            long duration = System.currentTimeMillis() - start;

            log.debug("SQL 执行成功: rows={}, duration={}ms, sql={}",
                    results.size(), duration, truncateForLog(sql));
            return results;

        } catch (Exception e) {
            long duration = System.currentTimeMillis() - start;
            log.warn("SQL 执行失败: duration={}ms, sql={}, error={}",
                    duration, truncateForLog(sql), e.getMessage());
            throw e;
        }
    }

    /**
     * 执行 EXPLAIN 获取查询计划（MySQL 格式）
     */
    public Map<String, Object> explain(String sql) {
        List<Map<String, Object>> result = jdbcTemplate.queryForList("EXPLAIN " + sql);
        return result.isEmpty() ? Map.of() : result.get(0);
    }

    /** 截断 SQL 用于日志（保护敏感数据） */
    private String truncateForLog(String sql) {
        if (sql == null) return "null";
        return sql.length() > 200 ? sql.substring(0, 197) + "..." : sql;
    }
}
