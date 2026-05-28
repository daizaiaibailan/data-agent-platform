package com.dataagent.core.security;

import com.dataagent.common.model.SecurityCheckResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * SQL 安全检查器 — 三层防护体系
 * <p>
 * 设计理念：不信任 LLM。即使 Prompt 里写了"只能生成 SELECT"，
 * LLM 仍可能由于幻觉、注入攻击、或上下文污染而生成危险 SQL。
 * 本检查器是最后一道防线。
 * <p>
 * ┌─────────────────────────────────────────────────┐
 * │ 第0层：关键词黑名单 — 正则匹配，最快（< 1μs）    │
 * │   拦截 DROP/DELETE/INSERT/UPDATE/TRUNCATE 等     │
 * ├─────────────────────────────────────────────────┤
 * │ 第1层：SQL 类型限制 — 只允许 SELECT 类语句      │
 * │   拦截 ALTER/CREATE/GRANT 等 DDL 语句           │
 * ├─────────────────────────────────────────────────┤
 * │ 第2层：硬约束                                    │
 * │   必须有 LIMIT、禁止多语句(分号攻击)、禁止系统表 │
 * └─────────────────────────────────────────────────┘
 */
@Slf4j
@Component
public class SqlSecurityChecker {

    // ═══════════════════════════════════════════════════
    // 第0层：关键词黑名单
    // 这些关键词只要出现就拒绝，不管上下文
    // ═══════════════════════════════════════════════════

    private static final Set<String> BLOCKED_KEYWORDS = Set.of(
            // --- 数据破坏类 ---
            "DROP", "TRUNCATE", "DELETE", "UPDATE", "INSERT", "REPLACE", "MERGE",

            // --- 结构变更类 ---
            "ALTER", "CREATE", "RENAME",

            // --- 权限类 ---
            "GRANT", "REVOKE", "DENY",

            // --- 执行类 ---
            "EXEC", "EXECUTE", "CALL",

            // --- 文件操作类 ---
            "INTO OUTFILE", "INTO DUMPFILE", "LOAD_FILE",
            "COPY", "\\COPY",

            // --- 系统表探测 ---
            "INFORMATION_SCHEMA", "PG_CATALOG", "PG_CLASS",

            // --- SQL 注入常用技巧 ---
            "SLEEP(", "BENCHMARK(", "WAITFOR",
            "UNION SELECT", "UNION ALL SELECT",

            // --- 危险函数 ---
            "PG_SLEEP(", "PG_READ_FILE(", "PG_WRITE_FILE(",
            "GEN_RANDOM_UUID(", "PG_BACKEND_PID("
    );

    // ═══════════════════════════════════════════════════
    // 第1层：允许的 SQL 类型白名单
    // ═══════════════════════════════════════════════════

    private static final Set<String> ALLOWED_PREFIXES = Set.of(
            "SELECT", "EXPLAIN", "DESC", "DESCRIBE", "SHOW", "WITH"
    );

    /**
     * 对 SQL 执行三层安全检查
     *
     * @param sql 待检查的 SQL 语句
     * @return 检查结果（是否安全 + 违规项列表）
     */
    public SecurityCheckResult check(String sql) {
        if (sql == null || sql.isBlank()) {
            return SecurityCheckResult.unsafe(List.of("SQL 为空"));
        }

        List<String> violations = new ArrayList<>();
        String upperSql = sql.toUpperCase().replaceAll("\\s+", " ").trim();

        // ──── 第0层：关键词黑名单 ────
        for (String keyword : BLOCKED_KEYWORDS) {
            if (upperSql.contains(keyword.toUpperCase())) {
                violations.add("禁止操作: " + keyword);
            }
        }

        // ──── 第1层：SQL 类型白名单 ────
        boolean startsAllowed = false;
        for (String prefix : ALLOWED_PREFIXES) {
            if (upperSql.startsWith(prefix)) {
                startsAllowed = true;
                break;
            }
        }
        if (!startsAllowed) {
            violations.add("SQL 必须以 " + String.join("/", ALLOWED_PREFIXES) + " 开头");
        }

        // ──── 第2层：硬约束 ────

        // 2.1 必须有 LIMIT
        // 为什么要强制 LIMIT？
        // 1. 防止全表扫描（可能几百万行，导致 OOM）
        // 2. 防止 LLM 幻觉生成无限制的查询
        // 3. 给用户明确的"这只是样本"的预期
        if (!upperSql.contains("LIMIT")) {
            violations.add("缺少 LIMIT 子句（必须限制返回行数）");
        }

        // 2.2 禁止多语句（分号注入检测）
        // 允许末尾单个分号（标准 SQL 语法），但禁止中间出现分号
        String trimmedSql = sql.trim();
        int semicolonCount = countOutsideQuotes(trimmedSql, ';');
        // 如果 SQL 以分号结尾，减去那一个（标准 SQL 末尾分号是正常的）
        if (trimmedSql.endsWith(";") && semicolonCount > 0) {
            semicolonCount--;
        }
        if (semicolonCount > 0) {
            violations.add("禁止多条 SQL 语句（检测到 " + semicolonCount + " 个分号）");
        }

        // 2.3 禁止行注释注入（-- 注释掉后面的 LIMIT）
        // 例如：SELECT * FROM users -- LIMIT 100
        // 这种情况 -- 后面的 LIMIT 被注释掉了，实际没有限制
        if (upperSql.contains("--") && upperSql.lastIndexOf("--") > upperSql.lastIndexOf("LIMIT")) {
            violations.add("LIMIT 被注释掉（行注释在 LIMIT 之后）");
        }

        // 2.4 长度限制（超长 SQL 可能是攻击载荷）
        if (sql.length() > 10000) {
            violations.add("SQL 过长 (" + sql.length() + " 字符)，可能为攻击载荷");
        }

        // ──── 返回结果 ────
        if (violations.isEmpty()) {
            return SecurityCheckResult.safe();
        }

        log.warn("SQL安全检查发现 {} 项违规: {}", violations.size(), violations);
        return SecurityCheckResult.unsafe(violations);
    }

    /**
     * 计算字符串中指定字符的出现次数（排除引号内的）
     * <p>
     * 为什么需要这个？
     * LLM 可能生成带字符串的 SQL：SELECT * FROM users WHERE name = 'hello;world'
     * 这个分号在引号内，不应该被当作多语句检测。
     *
     * @param sql    待检查的 SQL
     * @param target 要计数的字符
     * @return 引号外的出现次数
     */
    private int countOutsideQuotes(String sql, char target) {
        int count = 0;
        boolean inSingleQuote = false;
        boolean inDoubleQuote = false;

        for (int i = 0; i < sql.length(); i++) {
            char c = sql.charAt(i);

            if (c == '\'' && !inDoubleQuote) {
                // 单引号切换（排除双引号内的单引号）
                // 处理转义：'' 表示一个单引号字符
                if (i + 1 < sql.length() && sql.charAt(i + 1) == '\'') {
                    i++; // 跳过转义的单引号
                } else {
                    inSingleQuote = !inSingleQuote;
                }
            } else if (c == '"' && !inSingleQuote) {
                inDoubleQuote = !inDoubleQuote;
            } else if (c == target && !inSingleQuote && !inDoubleQuote) {
                count++;
            }
        }
        return count;
    }
}
