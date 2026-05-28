# 数据分析 Agent 平台

> 自然语言驱动的多 Agent 协作系统 — 说人话就能做数据分析

用户输入 `"本月各产品线销售额对比，画柱状图"`，系统自动完成 SQL 查询 → 图表生成 → 报告撰写。

![运行截图](docs/screenshots/截图.png)

## 技术栈

| 层级 | 技术 |
|------|------|
| 后端 | Java 21 + Spring Boot 3.3 + Spring AI + MySQL |
| 前端 | Vue 3 + Vite + Pinia + ECharts |
| LLM | DeepSeek API（兼容 OpenAI 协议） |
| 架构 | Supervisor-Worker + DAG 拓扑并发调度 |

## 快速开始

### 1. 准备环境

- JDK 21
- MySQL 8.0+
- Node.js 18+

### 2. 初始化数据库

```sql
CREATE DATABASE IF NOT EXISTS dataagent DEFAULT CHARSET utf8mb4;
```

导入测试数据：
```bash
mysql -u root -p dataagent < init_data.sql
```

### 3. 配置 API Key

编辑 `data-agent-api/src/main/resources/application.yml`：
```yaml
spring:
  ai:
    openai:
      api-key: sk-your-deepseek-key    # 改成你的 DeepSeek API Key
      base-url: https://api.deepseek.com
      chat:
        options:
          model: deepseek-chat
```

### 4. 启动后端

```bash
cd data-agent-platform
mvn clean install -DskipTests
java -jar data-agent-api/target/data-agent-api-1.0.0-SNAPSHOT.jar
```

### 5. 启动前端

```bash
cd data-agent-frontend
npm install
npm run dev
```

打开 http://localhost:5173

## 项目结构

```
├── data-agent-platform/              # Java 后端（Maven 多模块）
│   ├── data-agent-common/            # 公共模型、异常
│   ├── data-agent-core/              # Agent 实现、编排、安全
│   ├── data-agent-api/               # REST API、SSE 推送
│   ├── data-agent-persistence/       # JPA、Flyway 迁移
│   └── data-agent-observability/     # 指标、追踪、成本
└── data-agent-frontend/              # Vue 3 前端
    └── src/
        ├── components/               # ChatPanel、ChartPanel 等
        ├── stores/                   # Pinia 状态管理
        └── api/                      # SSE 客户端
```
