package com.dataagent.core.tool;

import com.dataagent.common.model.TableSchema;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 表结构查询工具 — 获取数据库表的列信息
 * <p>
 * 从 PostgreSQL 的 information_schema 中查询表结构，
 * 返回列名、类型、注释等信息，供 SQL Agent 生成 SQL 时参考。
 * <p>
 * 为什么需要这个工具？
 * LLM 不知道你的数据库里有哪些表、每个表有哪些列。
 * 这个工具把表结构作为上下文注入到 Prompt 中，LLM 才能生成正确的 SQL。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SchemaQueryTool {

    private final JdbcTemplate jdbcTemplate;

    /**
     * 获取与用户需求相关的表结构列表（MySQL 版）
     */
    public List<TableSchema> getRelevantSchemas(String userQuery) {
        List<TableSchema> schemas = new ArrayList<>();

        try {
            // 获取当前数据库名
            String dbName = jdbcTemplate.queryForObject("SELECT DATABASE()", String.class);

            // ── 1. 获取所有用户表 ──
            List<Map<String, Object>> tables = jdbcTemplate.queryForList(
                    "SELECT table_name FROM information_schema.tables " +
                    "WHERE table_schema = ? AND table_type = 'BASE TABLE' " +
                    "ORDER BY table_name LIMIT 50", dbName);

            // ── 2. 获取每个表的列信息 ──
            for (Map<String, Object> table : tables) {
                String tableName = (String) table.get("table_name");
                List<TableSchema.ColumnDef> columns = getColumnDefs(dbName, tableName);
                if (!columns.isEmpty()) {
                    schemas.add(new TableSchema(dbName, tableName, columns, null, List.of()));
                }
            }
            log.debug("获取到 {} 张表的结构", schemas.size());
        } catch (Exception e) {
            log.error("获取表结构失败", e);
        }
        return schemas;
    }

    private List<TableSchema.ColumnDef> getColumnDefs(String dbName, String tableName) {
        List<TableSchema.ColumnDef> columns = new ArrayList<>();

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT c.column_name, c.data_type, c.is_nullable, c.column_comment, " +
                "c.column_key = 'PRI' AS is_primary_key " +
                "FROM information_schema.columns c " +
                "WHERE c.table_schema = ? AND c.table_name = ? " +
                "ORDER BY c.ordinal_position",
                dbName, tableName);

        for (Map<String, Object> row : rows) {
            columns.add(new TableSchema.ColumnDef(
                    (String) row.get("column_name"),
                    (String) row.get("data_type"),
                    "YES".equals(row.get("is_nullable")),
                    (String) row.get("column_comment"),
                    (int) row.get("is_primary_key") == 1,
                    false,
                    List.of()
            ));
        }
        return columns;
    }
}
