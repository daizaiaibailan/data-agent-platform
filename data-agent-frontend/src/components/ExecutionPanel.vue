<template>
  <!--
    执行步骤面板 — 实时展示 Agent 执行进度
    <p>
    每个子任务显示为一行：
    ┌──────────────────────────────┐
    │ ✓ SQL查询          1.2s    │
    │   生成SQL + 执行 + 修复     │
    │ ⟳ 数据计算                  │
    │   计算环比增长率             │
    │ ○ 图表生成    (等待中)      │
    ├──────────────────────────────┤
    │ 进度: 2/4  总耗时: 4.2s    │
    │ 花费: $0.04                  │
    └──────────────────────────────┘
  -->
  <div class="execution-panel">
    <div class="panel-header">
      <span class="panel-title">执行过程</span>
      <span class="progress-text">{{ store.completedStepCount }}/{{ store.totalStepCount }}</span>
    </div>

    <!-- 进度条 -->
    <div class="progress-bar">
      <div class="progress-fill" :style="{ width: store.progress + '%' }"
           :class="{ done: store.phase === 'done', error: store.phase === 'error' }">
      </div>
    </div>

    <!-- 步骤列表 -->
    <div class="step-list">
      <div v-for="step in store.steps" :key="step.taskId"
           :class="['step-card', step.status]"
           @click="toggleExpand(step.taskId)">
        <div class="step-card-header">
          <span :class="['step-status-icon', step.status]">
            {{ statusIcon(step.status) }}
          </span>
          <span class="step-agent-badge">{{ agentLabel(step.agent) }}</span>
          <span class="step-name">{{ step.description }}</span>
          <span class="step-time" v-if="step.durationMs">{{ timeLabel(step.durationMs) }}</span>
        </div>

        <!-- 展开详情（代码等内容） -->
        <div v-if="expanded[step.taskId] && step.generatedCode" class="step-detail">
          <div class="code-label">{{ step.agent === 'sql' ? 'SQL' : '代码' }}</div>
          <pre class="code-block">{{ step.generatedCode }}</pre>
        </div>

        <div v-if="expanded[step.taskId] && step.status === 'failed'" class="step-detail error">
          <div class="code-label">错误信息</div>
          <pre class="code-block error-text">{{ step.detail }}</pre>
        </div>
      </div>

      <!-- 空状态 -->
      <div v-if="store.steps.length === 0 && store.isAnalyzing" class="empty-execution">
        <span class="pulse-dot"></span> 等待开始...
      </div>
    </div>

    <!-- 底部统计 -->
    <div class="panel-footer" v-if="store.phase === 'done'">
      <div class="stat-row">
        <span>总耗时</span>
        <span>{{ formatDuration(store.totalDurationMs) }}</span>
      </div>
      <div class="stat-row">
        <span>费用</span>
        <span>${{ (store.totalCostCents / 100).toFixed(4) }}</span>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, reactive } from 'vue'
import { useAgentStore } from '../stores/agent.js'

const store = useAgentStore()
const expanded = reactive({})

function toggleExpand(taskId) {
  expanded[taskId] = !expanded[taskId]
}

function statusIcon(status) {
  return { completed: '✓', running: '⟳', failed: '✗', pending: '○' }[status] || '○'
}

function agentLabel(type) {
  return { sql: 'SQL', code: '计算', viz: '图表', report: '报告' }[type] || type
}

function timeLabel(ms) {
  return ms < 1000 ? ms + 'ms' : (ms / 1000).toFixed(1) + 's'
}

function formatDuration(ms) {
  if (!ms) return '--'
  return timeLabel(ms)
}
</script>

<style scoped>
.execution-panel {
  display: flex; flex-direction: column; height: 100%;
  background: #0f172a;
}

/* ── 头部 ── */
.panel-header {
  display: flex; justify-content: space-between; align-items: center;
  padding: 12px 16px; border-bottom: 1px solid #1e293b;
}
.panel-title { font-size: 14px; font-weight: 600; color: #e2e8f0; }
.progress-text { font-size: 12px; color: #64748b; }

/* ── 进度条 ── */
.progress-bar {
  height: 3px; background: #1e293b; margin: 0;
}
.progress-fill {
  height: 100%; background: #3b82f6; transition: width 0.3s ease;
}
.progress-fill.done { background: #22c55e; }
.progress-fill.error { background: #ef4444; }

/* ── 步骤列表 ── */
.step-list {
  flex: 1; overflow-y: auto; padding: 8px;
  display: flex; flex-direction: column; gap: 4px;
}
.step-card {
  padding: 8px 10px; border-radius: 6px; cursor: pointer;
  transition: background 0.15s;
}
.step-card:hover { background: #1e293b; }
.step-card-header {
  display: flex; align-items: center; gap: 6px; font-size: 12px;
}
.step-status-icon { width: 16px; text-align: center; font-size: 12px; }
.step-status-icon.completed { color: #22c55e; }
.step-status-icon.running { color: #3b82f6; animation: spin 1s linear infinite; }
.step-status-icon.failed { color: #ef4444; }
.step-status-icon.pending { color: #475569; }
@keyframes spin { to { transform: rotate(360deg); } }

.step-agent-badge {
  font-size: 10px; padding: 1px 5px; border-radius: 3px;
  background: #334155; font-family: monospace; flex-shrink: 0;
}
.step-name {
  flex: 1; overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
  color: #cbd5e1;
}
.step-card.running .step-name { color: #93c5fd; }
.step-card.failed .step-name { color: #fca5a5; }
.step-time { color: #64748b; font-size: 11px; flex-shrink: 0; }

/* 展开详情 */
.step-detail { margin-top: 8px; padding: 0 0 0 22px; }
.code-label { font-size: 10px; color: #64748b; margin-bottom: 4px; text-transform: uppercase; }
.code-block {
  background: #0d1117; border: 1px solid #30363d; border-radius: 4px;
  padding: 8px; font-size: 11px; font-family: monospace;
  color: #c9d1d9; overflow-x: auto; white-space: pre-wrap; word-break: break-all;
  max-height: 200px; overflow-y: auto; margin: 0;
}
.error-text { color: #fca5a5; }

/* 空状态 */
.empty-execution {
  display: flex; align-items: center; gap: 8px; padding: 16px;
  color: #64748b; font-size: 13px;
}
.pulse-dot {
  width: 8px; height: 8px; border-radius: 50%; background: #3b82f6;
  animation: pulse 1s ease-in-out infinite;
}
@keyframes pulse {
  0%, 100% { opacity: 1; }
  50% { opacity: 0.3; }
}

/* ── 底部统计 ── */
.panel-footer {
  padding: 10px 16px; border-top: 1px solid #1e293b;
  display: flex; flex-direction: column; gap: 4px;
}
.stat-row {
  display: flex; justify-content: space-between; font-size: 12px;
  color: #64748b;
}
.stat-row span:last-child { color: #e2e8f0; font-family: monospace; }
</style>
