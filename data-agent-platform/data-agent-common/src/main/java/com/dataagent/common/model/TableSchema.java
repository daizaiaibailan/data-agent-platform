package com.dataagent.common.model;

import lombok.Builder;

import java.util.List;

/**
 * 数据库表结构 — 用于 Schema 检索和 SQL 生成上下文
 * <p>
 * SchemaQueryTool 从 PostgreSQL information_schema 查询得到表结构，
 * 压缩后注入到 SQL Agent 的 Prompt 中，帮助 LLM 生成正确的 SQL。
 */
@Builder
public record TableSchema(
        /** 模式名（默认 public） */
        String schemaName,

        /** 表名 */
        String tableName,

        /** 列定义列表 */
        List<ColumnDef> columns,

        /** 表注释（可选） */
        String tableComment,

        /** 业务同义词（用户可能用的不同叫法） */
        List<String> businessTerms
) {

    /**
     * 列定义
     */
    @Builder
    public record ColumnDef(
            /** 列名 */
            String name,

            /** 数据库类型（如 integer, varchar(50), timestamp） */
            String type,

            /** 是否可为空 */
            boolean nullable,

            /** 列注释 */
            String comment,

            /** 是否是主键 */
            boolean primaryKey,

            /** 是否有索引 */
            boolean indexed,

            /** 示例值（脱敏后，最多 3 个） */
            List<String> sampleValues
    ) {}
}
