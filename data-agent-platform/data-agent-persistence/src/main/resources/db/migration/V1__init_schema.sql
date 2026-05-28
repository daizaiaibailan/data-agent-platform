-- ═══════════════════════════════════════════════════════════
-- Flyway 数据库迁移 V1：初始化所有表
-- 
-- 运行时机：应用启动时自动执行（spring.flyway.enabled=true）
-- 
-- 表说明：
--   sessions          会话表（每次分析请求一条记录）
--   sub_tasks         子任务表（Agent执行记录）
--   llm_call_logs     LLM调用日志（成本追踪）
--   data_snapshots    数据快照（Agent间数据传递）
--   query_cache       查询缓存（相同SQL+参数命中直接返回）
--   schema_metadata   Schema元数据（混合检索的索引）
--   user_preferences  用户偏好（常用表、分析维度等）
--   feedback          用户反馈（评分 + 评价）
-- ═══════════════════════════════════════════════════════════

-- 启用必要的扩展
CREATE EXTENSION IF NOT EXISTS "uuid-ossp";
CREATE EXTENSION IF NOT EXISTS "pgcrypto";
CREATE EXTENSION IF NOT EXISTS "vector";

-- ─────────────────────────────────────────────────────────
-- 1. 会话表
-- ─────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS sessions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id VARCHAR(128) NOT NULL,
    query TEXT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'RUNNING',
    query_hash VARCHAR(64),
    final_response TEXT,
    total_cost_cents INTEGER DEFAULT 0,
    total_duration_ms BIGINT,
    error TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    completed_at TIMESTAMPTZ,
    version BIGINT DEFAULT 0
);

-- ─────────────────────────────────────────────────────────
-- 2. 子任务表
-- ─────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS sub_tasks (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    session_id UUID NOT NULL REFERENCES sessions(id) ON DELETE CASCADE,
    parent_task_id UUID REFERENCES sub_tasks(id),
    task_order INTEGER NOT NULL,
    agent_type VARCHAR(20) NOT NULL,
    description TEXT NOT NULL,
    depends_on UUID[] DEFAULT '{}',
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    generated_code TEXT,
    output_data JSONB,
    error TEXT,
    retry_count INTEGER DEFAULT 0,
    duration_ms INTEGER,
    llm_calls INTEGER DEFAULT 0,
    cost_cents INTEGER DEFAULT 0,
    started_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ
);

-- ─────────────────────────────────────────────────────────
-- 3. LLM 调用日志表
-- ─────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS llm_call_logs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    task_id UUID REFERENCES sub_tasks(id),
    agent_type VARCHAR(20),
    model VARCHAR(64),
    provider VARCHAR(32),
    prompt_tokens INTEGER,
    completion_tokens INTEGER,
    total_tokens INTEGER,
    latency_ms INTEGER,
    cost_cents INTEGER,
    success BOOLEAN DEFAULT true,
    error TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- ─────────────────────────────────────────────────────────
-- 4. 数据快照表（Agent间数据传递）
-- ─────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS data_snapshots (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    task_id UUID NOT NULL REFERENCES sub_tasks(id),
    snapshot_key VARCHAR(128) NOT NULL,
    data JSONB NOT NULL,
    row_count INTEGER,
    size_bytes INTEGER,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE(task_id, snapshot_key)
);

-- ─────────────────────────────────────────────────────────
-- 5. 查询缓存
-- ─────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS query_cache (
    cache_key VARCHAR(256) PRIMARY KEY,
    sql_text TEXT NOT NULL,
    result JSONB NOT NULL,
    row_count INTEGER,
    execution_ms INTEGER,
    hit_count INTEGER DEFAULT 1,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    expires_at TIMESTAMPTZ NOT NULL DEFAULT NOW() + INTERVAL '5 minutes'
);

-- ─────────────────────────────────────────────────────────
-- 6. Schema 元数据（混合检索：向量 + 全文）
-- ─────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS schema_metadata (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    schema_name VARCHAR(128) NOT NULL DEFAULT 'public',
    table_name VARCHAR(128) NOT NULL,
    column_name VARCHAR(128) NOT NULL,
    data_type VARCHAR(64),
    is_nullable BOOLEAN DEFAULT true,
    description TEXT,
    business_terms TEXT[],
    sample_values TEXT[],
    usage_count INTEGER DEFAULT 0,
    embedding VECTOR(1536),
    search_vector TSVECTOR
        GENERATED ALWAYS AS (
            setweight(to_tsvector('simple', COALESCE(table_name, '')), 'A') ||
            setweight(to_tsvector('simple', COALESCE(column_name, '')), 'B') ||
            setweight(to_tsvector('simple', COALESCE(description, '')), 'C') ||
            setweight(to_tsvector('simple',
                COALESCE(array_to_string(business_terms, ' '), '')), 'B')
        ) STORED,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE(schema_name, table_name, column_name)
);

-- HNSW 向量索引（比 IVF 快，适合高频查询场景）
CREATE INDEX IF NOT EXISTS idx_schema_embedding_hnsw ON schema_metadata
    USING hnsw (embedding vector_cosine_ops)
    WITH (m = 16, ef_construction = 200);

-- GIN 全文索引
CREATE INDEX IF NOT EXISTS idx_schema_search_vector ON schema_metadata
    USING gin (search_vector);

-- ─────────────────────────────────────────────────────────
-- 7. 用户偏好表
-- ─────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS user_preferences (
    user_id VARCHAR(128) PRIMARY KEY,
    preferred_tables TEXT[],
    preferred_dimensions TEXT[],
    preferred_chart_types TEXT[],
    language VARCHAR(10) DEFAULT 'zh-CN',
    timezone VARCHAR(50) DEFAULT 'Asia/Shanghai',
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- ─────────────────────────────────────────────────────────
-- 8. 用户反馈表
-- ─────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS feedback (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    session_id UUID NOT NULL REFERENCES sessions(id),
    rating INTEGER CHECK (rating BETWEEN 1 AND 5),
    category VARCHAR(50),
    comment TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- ─────────────────────────────────────────────────────────
-- 普通索引（查询性能优化）
-- ─────────────────────────────────────────────────────────
CREATE INDEX IF NOT EXISTS idx_sessions_user ON sessions(user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_sessions_status ON sessions(status);
CREATE INDEX IF NOT EXISTS idx_sessions_query_hash ON sessions(query_hash);

CREATE INDEX IF NOT EXISTS idx_sub_tasks_session ON sub_tasks(session_id);
CREATE INDEX IF NOT EXISTS idx_sub_tasks_status ON sub_tasks(status);

CREATE INDEX IF NOT EXISTS idx_llm_logs_task ON llm_call_logs(task_id);
CREATE INDEX IF NOT EXISTS idx_llm_logs_created ON llm_call_logs(created_at);

CREATE INDEX IF NOT EXISTS idx_data_snapshots_task ON data_snapshots(task_id);

CREATE INDEX IF NOT EXISTS idx_query_cache_expires ON query_cache(expires_at);

CREATE INDEX IF NOT EXISTS idx_schema_usage ON schema_metadata(usage_count DESC);
