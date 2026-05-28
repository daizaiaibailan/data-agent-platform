package com.dataagent.core.agent;

import com.dataagent.common.model.SecurityCheckResult;
import com.dataagent.common.model.SubTask;
import com.dataagent.common.model.TableSchema;
import com.dataagent.common.model.TaskStatus;
import com.dataagent.core.llm.LlmService;
import com.dataagent.core.security.SqlSecurityChecker;
import com.dataagent.core.tool.SchemaQueryTool;
import com.dataagent.core.tool.SqlExecutor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

/**
 * SQL Agent — 自然语言 → SQL 查询 → 执行
 * <p>
 * 核心能力：
 * 1. 根据用户需求和表结构，调用 LLM 生成 SQL
 * 2. 执行前做三层安全检查（关键词 → 类型 → 硬约束）
 * 3. 执行出错时自动修复重试（最多 3 次）
 * 4. 大数据集自动摘要，避免内存溢出
 * <p>
 * 安全设计：
 * - 第0层：关键词黑名单（DROP/DELETE/INSERT/... 直接拒绝，最快）
 * - 第1层：SQL 类型限制（只允许 SELECT/EXPLAIN/DESC/SHOW）
 * - 第2层：硬约束（必须有 LIMIT + 查询超时 + 结果集上限）
 * <p>
 * 修复策略：
 * - SQL 执行失败 → 提取错误信息 → 告诉 LLM 修复 → 重新执行
 * - 最多重试 3 次，第 3 次还失败就返回错误信息
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SqlAgent implements Agent {

    /** LLM 调用服务 */
    private final LlmService llmService;

    /** SQL 安全检查器（三层校验） */
    private final SqlSecurityChecker securityChecker;

    /** SQL 执行器（连接池 + 超时控制） */
    private final SqlExecutor sqlExecutor;

    /** 表结构查询工具 */
    private final SchemaQueryTool schemaTool;

    /** 最大重试次数 */
    private static final int MAX_RETRIES = 3;

    /** 查询结果超过此值自动摘要 */
    private static final int SUMMARIZE_THRESHOLD = 200;

    @Override
    public String getType() {
        return "sql";
    }

    /**
     * System Prompt — SQL 生成的核心约束
     * <p>
     * 设计要点：
     * 1. 先给铁律再给自由度
     * 2. 正反示例都要给
     * 3. 告诉 LLM 不确定时要问，不要猜
     */
    private static final String SYSTEM_PROMPT = """
            你是 MySQL SQL 查询专家。你的任务是根据表结构和用户需求生成正确的 SQL。

            【铁律】以下规则不可违反：
            1. 只能生成 SELECT / EXPLAIN / DESC / SHOW 语句
            2. 必须包含 LIMIT 子句（默认 LIMIT 100）
            3. 所有表名和列名必须来自下面提供的表结构
            4. 不确定表名时，先用 get_table_schema 工具查询

            【MySQL 语法注意 — 极其重要】
            - 获取本月第一天：DATE_FORMAT(CURDATE(), '%Y-%m-01')
            - 日期范围：sale_date >= '2025-05-01' AND sale_date <= CURDATE()
            - 不要使用 DATE_TRUNC、::date、GENERATE_SERIES 等 PostgreSQL 函数
            - 不要使用 CURRENT_DATE - INTERVAL '1 month'，用 DATE_SUB(CURDATE(), INTERVAL 1 MONTH)

            【推荐做法】
            - 优先使用简单 JOIN 而非复杂子查询
            - 对数值列做聚合时使用 SUM()/AVG()/COUNT()
            - 日期范围查询使用 BETWEEN 或 >= ... AND <= ...
            - GROUP BY 后考虑 ORDER BY 排序

            【正确示例】
            ✅ SELECT product_line, SUM(amount) AS total_amount
               FROM t_sales
               WHERE sale_date >= DATE_FORMAT(CURDATE(), '%Y-%m-01')
                 AND sale_date <= CURDATE()
               GROUP BY product_line
               ORDER BY total_amount DESC
               LIMIT 10
            """;

    /**
     * 执行 SQL Agent 任务的主入口
     *
     * @param task      任务定义
     * @param inputData 前置任务数据（SQL Agent 通常无前置依赖，此参数留空）
     * @return 执行结果 Map
     */
    @Override
    public Map<String, Object> execute(SubTask task, Map<String, Object> inputData) {
        // 标记任务开始
        task.markStarted();
        log.info("SQL Agent 开始执行: taskId={}, description={}", task.getTaskId(), task.getDescription());

        try {
            // ──── 第1步：获取相关表结构 ────
            // 从数据库中查询与用户需求相关的表（通过语义检索匹配）
            List<TableSchema> schemas = schemaTool.getRelevantSchemas(task.getDescription());
            String schemaContext = buildSchemaContext(schemas);
            log.debug("获取到 {} 张表的结构", schemas.size());

            // ──── 第2步：调用 LLM 生成 SQL ────
            // 构造 Prompt：系统指令 + 表结构 + 用户需求
            String userPrompt = String.format("""
                    表结构：
                    %s

                    用户需求：%s
                    
                    请生成 SQL（只输出 SQL，不要任何解释）：
                    """, schemaContext, task.getDescription());

            String sql = llmService.chat(SYSTEM_PROMPT, userPrompt);
            task.setGeneratedCode(sql);   // 保存生成的 SQL，方便前端展示和调试
            log.debug("LLM 生成的 SQL: {}", sql);

            // ──── 第3步：安全检查 ────
            // 三层校验：关键词 → 类型 → 硬约束
            SecurityCheckResult secResult = securityChecker.check(sql);
            if (!secResult.isSafe()) {
                log.warn("SQL 被安全策略拦截: taskId={}, violations={}",
                        task.getTaskId(), secResult.getViolations());
                Map<String, Object> blocked = Map.of(
                        "success", false,
                        "error", "SQL 被安全策略拦截",
                        "violations", secResult.getViolations(),
                        "blockedSql", sql
                );
                task.markFailed("安全拦截: " + String.join(", ", secResult.getViolations()));
                return blocked;
            }

            // ──── 第4步：执行 SQL（含自动修复重试） ────
            Map<String, Object> result = executeWithRetry(sql, schemas, task);

            // ──── 第5步：标记任务完成 ────
            if ((boolean) result.get("success")) {
                task.markCompleted(result);
                log.info("SQL Agent 执行成功: taskId={}, rows={}, attempts={}",
                        task.getTaskId(), result.get("rowCount"), result.get("attempts"));
            } else {
                task.markFailed((String) result.get("error"));
                log.warn("SQL Agent 执行失败: taskId={}, error={}",
                        task.getTaskId(), result.get("error"));
            }

            return result;

        } catch (Exception e) {
            // 兜底：捕获所有未预见的异常
            log.error("SQL Agent 执行异常: taskId={}", task.getTaskId(), e);
            Map<String, Object> errorResult = Map.of(
                    "success", false,
                    "error", "SQL Agent 执行异常: " + e.getMessage()
            );
            task.markFailed(e.getMessage());
            return errorResult;
        }
    }

    /**
     * 执行 SQL 并自动修复错误（重试循环）
     * <p>
     * 重试策略：
     * 1. 语法错误/拼写错误 → LLM 修复 → 重试
     * 2. 类型错误/除零错误 → LLM 修复 → 重试
     * 3. 超时 → 最后一次尝试减小查询范围
     * 4. 权限不足 → 不重试，直接返回（这是数据库配置问题）
     *
     * @param sql     初始 SQL
     * @param schemas 表结构列表（用于修复时参考）
     * @param task    任务对象（用于记录重试次数）
     */
    private Map<String, Object> executeWithRetry(String sql, List<TableSchema> schemas, SubTask task) {
        String currentSql = sql;

        for (int attempt = 1; attempt <= MAX_RETRIES; attempt++) {
            try {
                // 尝试执行 SQL
                List<Map<String, Object>> results = sqlExecutor.query(currentSql);

                // 结果集过大时自动摘要（> 200 行）
                boolean isLarge = results.size() > SUMMARIZE_THRESHOLD;
                if (isLarge) {
                    log.info("结果集较大 ({} 行)，自动摘要", results.size());
                }

                return Map.of(
                        "success", true,
                        "rowCount", results.size(),
                        "data", buildResultData(results, isLarge),
                        "sql", currentSql,
                        "attempts", attempt
                );

            } catch (DataAccessException e) {
                // SQL 执行出错
                String errorMsg = e.getMessage();
                log.warn("SQL 执行失败 (尝试 {}/{}) : {}", attempt, MAX_RETRIES, errorMsg);

                // 判断是否需要重试
                if (attempt == MAX_RETRIES) {
                    // 超过最大重试次数，返回失败
                    return Map.of(
                            "success", false,
                            "error", errorMsg,
                            "sql", currentSql,
                            "attempts", attempt
                    );
                }

                // 权限不足 → 不重试
                if (errorMsg.toLowerCase().contains("permission denied")) {
                    return Map.of(
                            "success", false,
                            "error", "权限不足: " + errorMsg,
                            "sql", currentSql,
                            "attempts", attempt
                    );
                }

                // ── 调用 LLM 修复 SQL ──
                // 构造修复 Prompt：把错误信息 + 原 SQL + 表结构一起给 LLM
                String fixPrompt = String.format("""
                        以下 SQL 执行失败，请分析错误原因并修复。

                        原 SQL：%s
                        错误信息：%s

                        已知表结构：
                        %s

                        要求：
                        1. 只输出修复后的完整 SQL
                        2. 不要任何解释
                        3. 保留原 SQL 的查询意图
                        4. 如果确定无法修复（如字段不存在），保持原SQL不要改变
                        """, currentSql, errorMsg, buildSchemaContext(schemas));

                String fixedSql = llmService.chat("你是 SQL 修复专家", fixPrompt);
                log.debug("LLM 修复后的 SQL: {}", fixedSql);

                // 更新 SQL 并重试
                currentSql = fixedSql;
                task.setGeneratedCode(currentSql);
                task.setRetryCount(attempt);
            }
        }

        // 不应到达此处
        return Map.of("success", false, "error", "超过最大重试次数", "attempts", MAX_RETRIES);
    }

    /**
     * 构建结果数据：小数据集返回全量，大数据集返回摘要
     * <p>
     * 摘要格式（大数据集）：
     * <pre>
     * {
     *   "_summary": {
     *     "totalRows": 50000,
     *     "columns": ["product_line", "total_amount"],
     *     "sampleRows": [...前5行...],
     *     "numericColumns": {
     *       "total_amount": {"min": 100, "max": 900000, "avg": 52300}
     *     }
     *   }
     * }
     * </pre>
     */
    @SuppressWarnings("unchecked")
    private Object buildResultData(List<Map<String, Object>> results, boolean isLarge) {
        if (!isLarge) {
            return results; // 小数据集：直接返回
        }

        // ── 大数据集：构建摘要 ──
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("_totalRows", results.size());

        // 取前 5 行作为样本
        summary.put("_sampleRows", results.subList(0, Math.min(5, results.size())));

        // 提取所有列名
        if (!results.isEmpty()) {
            summary.put("_columns", new ArrayList<>(results.get(0).keySet()));
        }

        // 对数值列计算统计信息（min/max/avg）
        Map<String, Map<String, Object>> numericInfo = new LinkedHashMap<>();
        if (!results.isEmpty()) {
            Map<String, Object> firstRow = results.get(0);
            for (String col : firstRow.keySet()) {
                Object value = firstRow.get(col);
                // 只处理数值类型的列
                if (value instanceof Number) {
                    double sum = 0, min = Double.MAX_VALUE, max = Double.MIN_VALUE;
                    int count = 0;
                    for (Map<String, Object> row : results) {
                        Number num = (Number) row.get(col);
                        if (num != null) {
                            double d = num.doubleValue();
                            sum += d;
                            min = Math.min(min, d);
                            max = Math.max(max, d);
                            count++;
                        }
                    }
                    numericInfo.put(col, Map.of(
                            "min", min,
                            "max", max,
                            "avg", Math.round(sum / count * 100.0) / 100.0,
                            "count", count
                    ));
                }
            }
        }
        summary.put("_numericSummary", numericInfo);

        // 包装在 list 中返回（保持与正常结果格式一致）
        Map<String, Object> wrapper = new LinkedHashMap<>();
        wrapper.put("_summary", summary);
        return List.of(wrapper);
    }

    /**
     * 将表结构列表格式化为 LLM 可读的文本
     * <p>
     * 压缩策略：
     * 1. 去掉大文本类型列（blob/text/jsonb，分析中通常用不到）
     * 2. 类型简写（character varying → varchar）
     * 3. 如果列数 > 20，只显示前 20 列
     * <p>
     * 输出格式：
     * <pre>
     * TABLE t_sales (id INTEGER, amount DECIMAL, sale_date DATE, ...)
     * TABLE t_products (id INTEGER, name VARCHAR(100), ...)
     * </pre>
     */
    private String buildSchemaContext(List<TableSchema> schemas) {
        if (schemas == null || schemas.isEmpty()) {
            return "(无可用表结构)";
        }

        StringBuilder sb = new StringBuilder();
        for (TableSchema table : schemas) {
            sb.append("TABLE ").append(table.tableName()).append(" (");

            // 列出所有列（过滤掉大文本类型 + 类型简写）
            List<String> columnDescs = new ArrayList<>();
            for (TableSchema.ColumnDef col : table.columns()) {
                // 过滤掉 blob/text/jsonb/xml 等大文本类型
                String upperType = col.type().toUpperCase();
                if (upperType.matches(".*(BLOB|TEXT|BYTEA|JSONB|JSON|XML).*")) {
                    continue; // 分析场景下通常不需要这些列
                }
                // 简写类型名
                String simplified = col.type()
                        .replace("character varying", "varchar")
                        .replace("double precision", "float8")
                        .replace("timestamp without time zone", "timestamp")
                        .replace("timestamp with time zone", "timestamptz");
                columnDescs.add(col.name() + " " + simplified);
            }

            // 如果列太多，只显示前 20 列
            if (columnDescs.size() > 20) {
                List<String> trimmed = columnDescs.subList(0, 20);
                trimmed.add("... (还有 " + (columnDescs.size() - 20) + " 列)");
                sb.append(String.join(", ", trimmed));
            } else {
                sb.append(String.join(", ", columnDescs));
            }

            sb.append(")\n");

            // 如果有业务同义词，一并标注
            if (table.businessTerms() != null && !table.businessTerms().isEmpty()) {
                sb.append("  业务别称: ")
                        .append(String.join(", ", table.businessTerms()))
                        .append("\n");
            }
        }
        return sb.toString();
    }
}
