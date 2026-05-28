package com.dataagent.persistence.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * Schema 元数据实体 — 对应 schema_metadata 表
 * <p>
 * 存储数据库表和列的元信息，支持混合检索（向量 + 全文）。
 * SQL Agent 通过检索此表找到与用户需求相关的表和列。
 * <p>
 * 检索方式：
 * 1. 向量检索：用户查询 → embedding → pgvector 余弦相似度
 * 2. 全文检索：用户查询 → tsquery → PostgreSQL GIN 索引
 * 3. 混合检索：RRF 融合两路结果
 */
@Entity
@Table(name = "schema_metadata", indexes = {
        @Index(name = "idx_schema_usage", columnList = "usage_count DESC")
}, uniqueConstraints = {
        @UniqueConstraint(columnNames = {"schema_name", "table_name", "column_name"})
})
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SchemaMetadataEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** 模式名（默认 public） */
    @Column(name = "schema_name", nullable = false, length = 128)
    @Builder.Default
    private String schemaName = "public";

    /** 表名 */
    @Column(name = "table_name", nullable = false, length = 128)
    private String tableName;

    /** 列名 */
    @Column(name = "column_name", nullable = false, length = 128)
    private String columnName;

    /** 数据库类型 */
    @Column(name = "data_type", length = 64)
    private String dataType;

    /** 是否可为空 */
    @Column(name = "is_nullable")
    @Builder.Default
    private Boolean isNullable = true;

    /** 列注释 */
    @Column(columnDefinition = "TEXT")
    private String description;

    /** 业务同义词（逗号分隔） */
    @Column(name = "business_terms", length = 500)
    private String businessTerms;

    /** 示例值（逗号分隔，脱敏后） */
    @Column(name = "sample_values", length = 1000)
    private String sampleValues;

    /** 查询热度（越常被引用，热度越高） */
    @Column(name = "usage_count")
    @Builder.Default
    private Integer usageCount = 0;

    /** 
     * 嵌入向量（MySQL不支持，简化为标志字段）
     * 生产环境建议用独立的向量数据库（Milvus/Qdrant）
     */
    @Column(name = "is_indexed")
    @Builder.Default
    private Boolean isIndexed = false;

    /** 最后更新时间 */
    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private Instant updatedAt = Instant.now();

    /**
     * 生成用于嵌入的文本（列名 + 类型 + 注释 + 业务同义词）
     */
    public String toEmbeddingText() {
        StringBuilder sb = new StringBuilder();
        sb.append(tableName).append(" ");
        sb.append(columnName).append(" ");
        sb.append(dataType != null ? dataType : "").append(" ");
        if (description != null) sb.append(description).append(" ");
        if (businessTerms != null) {
            sb.append(String.join(" ", businessTerms));
        }
        return sb.toString();
    }
}
