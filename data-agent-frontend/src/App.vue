<template>
  <!--
    数据分析 Agent 平台 — 主布局
    ┌──────────┬────────────────────────┐
    │          │                        │
    │  Chat    │   Content Panel        │
    │  Panel   │   (报告/图表/代码)      │
    │          │                        │
    ├──────────┤                        │
    │  Input   │                        │
    └──────────┴────────────────────────┘
    右侧：执行步骤侧边栏（可收起）
  -->
  <div class="app-container">
    <!-- 顶部导航 -->
    <header class="app-header">
      <div class="header-left">
        <span class="logo">📊</span>
        <h1>数据分析 Agent</h1>
        <span class="badge" v-if="store.isAnalyzing">分析中...</span>
        <span class="badge success" v-else-if="store.phase === 'done'">就绪</span>
      </div>
      <div class="header-right">
        <button class="btn-ghost" @click="store.clearSession()" :disabled="store.isAnalyzing">
          新建会话
        </button>
      </div>
    </header>

    <!-- 主体区域 -->
    <main class="app-main">
      <!-- 左侧：对话面板 -->
      <ChatPanel class="panel-left" />

      <!-- 中间：内容面板 -->
      <div class="panel-center">
        <ReportViewer v-if="store.report" :content="store.report" />
        <ChartPanel v-if="store.charts.length > 0" :charts="store.charts" />
        <div class="empty-state" v-if="!store.report && !store.isAnalyzing && store.messages.length === 0">
          <div class="empty-icon">💡</div>
          <h2>数据分析 Agent 平台</h2>
          <p>用自然语言提问，自动完成 SQL 查询、数据处理、图表生成</p>
          <div class="example-queries">
            <span class="example-label">试试这些例子：</span>
            <button v-for="q in examples" :key="q" @click="quickQuery(q)" class="example-btn">
              {{ q }}
            </button>
          </div>
        </div>
      </div>

      <!-- 右侧：执行步骤面板 -->
      <ExecutionPanel v-if="store.steps.length > 0" class="panel-right" />
    </main>

    <!-- 底部状态栏 -->
    <footer class="app-footer" v-if="store.phase === 'done'">
      <span>耗时: {{ formatDuration(store.totalDurationMs) }}</span>
      <span>花费: ${{ (store.totalCostCents / 100).toFixed(4) }}</span>
      <span>任务: {{ store.completedStepCount }}/{{ store.totalStepCount }}</span>
    </footer>
  </div>
</template>

<script setup>
import { useAgentStore } from './stores/agent.js'
import { analyzeStream } from './api/agent.js'
import ChatPanel from './components/ChatPanel.vue'
import ExecutionPanel from './components/ExecutionPanel.vue'
import ChartPanel from './components/ChartPanel.vue'
import ReportViewer from './components/ReportViewer.vue'

const store = useAgentStore()

// 示例问题
const examples = [
  '本月各产品线的销售额对比',
  '上季度各区域的订单增长趋势',
  '最近30天用户活跃度分析'
]

function quickQuery(q) {
  store.startAnalysis(q)
  // 发起 SSE 流式请求
  analyzeStream(
    { query: q, userId: store.userId, sessionId: store.sessionId },
    {
      onEvent: (event) => store.handleSSEEvent(event),
      onError: (err) => { store.isAnalyzing = false; store.error = err.message },
      onDone: () => {}
    }
  )
}

function formatDuration(ms) {
  if (ms < 1000) return ms + 'ms'
  return (ms / 1000).toFixed(1) + 's'
}
</script>

<style scoped>
.app-container {
  display: flex;
  flex-direction: column;
  height: 100vh;
  background: #0f172a;
  color: #e2e8f0;
  font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif;
}

/* ── 顶部导航 ── */
.app-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 0 20px;
  height: 52px;
  background: #1e293b;
  border-bottom: 1px solid #334155;
  flex-shrink: 0;
}
.header-left { display: flex; align-items: center; gap: 10px; }
.logo { font-size: 22px; }
h1 { font-size: 16px; font-weight: 600; margin: 0; }
.badge {
  font-size: 12px; padding: 2px 8px; border-radius: 10px;
  background: #3b82f6; color: white;
}
.badge.success { background: #22c55e; }
.btn-ghost {
  background: none; border: 1px solid #475569; color: #94a3b8;
  padding: 6px 14px; border-radius: 6px; font-size: 13px; cursor: pointer;
}
.btn-ghost:hover:not(:disabled) { background: #334155; color: white; }

/* ── 主体 ── */
.app-main {
  display: flex;
  flex: 1;
  overflow: hidden;
}
.panel-left {
  width: 400px;
  flex-shrink: 0;
  border-right: 1px solid #334155;
  display: flex;
  flex-direction: column;
}
.panel-center {
  flex: 1;
  overflow-y: auto;
  padding: 24px;
}
.panel-right {
  width: 320px;
  flex-shrink: 0;
  border-left: 1px solid #334155;
  overflow-y: auto;
}

/* ── 空状态 ── */
.empty-state {
  display: flex; flex-direction: column; align-items: center;
  justify-content: center; height: 100%; text-align: center;
  padding: 40px;
}
.empty-icon { font-size: 48px; margin-bottom: 16px; }
.empty-state h2 { font-size: 24px; margin: 0 0 8px; color: #f1f5f9; }
.empty-state p { color: #94a3b8; margin-bottom: 24px; }
.example-queries { display: flex; flex-wrap: wrap; gap: 8px; justify-content: center; }
.example-label { width: 100%; color: #64748b; font-size: 13px; margin-bottom: 4px; }
.example-btn {
  background: #1e293b; border: 1px solid #334155; color: #3b82f6;
  padding: 8px 16px; border-radius: 20px; font-size: 13px; cursor: pointer;
  transition: all 0.2s;
}
.example-btn:hover { background: #1d4ed8; color: white; border-color: #1d4ed8; }

/* ── 底部状态栏 ── */
.app-footer {
  display: flex; gap: 24px; padding: 8px 20px;
  background: #1e293b; border-top: 1px solid #334155;
  font-size: 12px; color: #64748b; flex-shrink: 0;
}
</style>
