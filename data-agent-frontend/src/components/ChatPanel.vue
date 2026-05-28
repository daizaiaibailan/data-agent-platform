<template>
  <!--
    对话面板 — 用户与 Agent 的交互区域
    ┌────────────────────────────┐
    │  消息列表（滚动）          │
    │  用户：上月销售额对比      │
    │  Agent：[分析中...]        │
    │    ✓ SQL查询 (0.8s)       │
    │    ✓ 环比计算 (1.2s)      │
    │    ⟳ 生成图表...           │
    │  Agent：根据分析结果...    │
    ├────────────────────────────┤
    │  [输入框]           [发送] │
    └────────────────────────────┘
  -->
  <div class="chat-panel">
    <!-- 消息列表 -->
    <div class="messages" ref="messagesEl">
      <div v-for="(msg, i) in store.messages" :key="i" :class="['message', msg.role]">
        <!-- 用户消息 -->
        <div v-if="msg.role === 'user'" class="msg-user">
          <div class="msg-avatar user-avatar">👤</div>
          <div class="msg-bubble user-bubble">{{ msg.content }}</div>
        </div>

        <!-- Agent 消息 -->
        <div v-else class="msg-assistant">
          <div class="msg-avatar agent-avatar">🤖</div>
          <div class="msg-content">
            <!-- 执行进度（流式时显示） -->
            <div v-if="msg.isStreaming && msg.steps?.length" class="msg-steps">
              <div v-for="step in msg.steps" :key="step.taskId" :class="['step-item', step.status]">
                <span class="step-icon">
                  {{ step.status === 'completed' ? '✓' : step.status === 'running' ? '⟳' : step.status === 'failed' ? '✗' : '○' }}
                </span>
                <span class="step-agent">{{ agentLabel(step.agent) }}</span>
                <span class="step-desc">{{ step.description }}</span>
                <span class="step-time" v-if="step.durationMs">{{ step.durationMs }}ms</span>
              </div>
            </div>

            <!-- 追问（需求不明确时） -->
            <div v-if="store.clarificationQuestion && i === store.messages.length - 1" class="clarification-box">
              <p>{{ store.clarificationQuestion }}</p>
              <div class="clarification-options" v-if="store.clarificationOptions.length">
                <button v-for="opt in store.clarificationOptions" :key="opt"
                        @click="$emit('quickQuery', opt)" class="clarify-btn">
                  {{ opt }}
                </button>
              </div>
            </div>

            <!-- 报告内容（流式/最终） -->
            <div v-if="msg.content && !msg.isStreaming" class="msg-report" v-html="renderMarkdown(msg.content)"></div>
            <div v-if="msg.content && msg.isStreaming" class="msg-report streaming">
              {{ msg.content }}
            </div>

            <!-- 加载动画 -->
            <div v-if="msg.isStreaming && !msg.content" class="typing-indicator">
              <span></span><span></span><span></span>
            </div>
          </div>
        </div>
      </div>
      <div ref="bottomEl"></div>
    </div>

    <!-- 输入区域 -->
    <div class="input-area">
      <textarea
        v-model="inputText"
        @keydown.enter.exact.prevent="sendMessage"
        @keydown.enter.shift.exact="inputText += '\n'"
        placeholder="输入分析问题，如：上月各产品线销售额对比"
        :disabled="store.isAnalyzing"
        rows="2"
        class="input-box"
      ></textarea>
      <button @click="sendMessage"
              :disabled="!inputText.trim() || store.isAnalyzing"
              class="send-btn">
        {{ store.isAnalyzing ? '分析中...' : '发送' }}
      </button>
    </div>
  </div>
</template>

<script setup>
import { ref, nextTick, watch } from 'vue'
import { useAgentStore } from '../stores/agent.js'
import { analyzeStream } from '../api/agent.js'
import { marked } from 'marked'
import DOMPurify from 'dompurify'

const store = useAgentStore()
const inputText = ref('')
const messagesEl = ref(null)
const bottomEl = ref(null)
let currentSSE = null

/** Agent 类型中文标签 */
function agentLabel(type) {
  const map = { sql: 'SQL查询', code: '数据计算', viz: '图表生成', report: '报告撰写' }
  return map[type] || type
}

/** 发送消息 */
function sendMessage() {
  const query = inputText.value.trim()
  if (!query || store.isAnalyzing) return

  inputText.value = ''

  // 取消之前的连接
  if (currentSSE) { currentSSE.cancel(); currentSSE = null }

  // 更新状态
  store.startAnalysis(query)

  // 建立 SSE 连接
  currentSSE = analyzeStream(
    { query, userId: store.userId, sessionId: store.sessionId },
    {
      onEvent: (event) => {
        store.handleSSEEvent(event)
        scrollToBottom()
      },
      onError: (err) => {
        console.error('SSE 错误:', err)
        store.phase = 'error'
        store.isAnalyzing = false
        store.error = err.message
      },
      onDone: () => {
        currentSSE = null
        scrollToBottom()
      }
    }
  )
}

/** 渲染 Markdown 为安全 HTML */
function renderMarkdown(text) {
  if (!text) return ''
  const html = marked.parse(text)
  return DOMPurify.sanitize(html)
}

/** 滚动到底部 */
function scrollToBottom() {
  nextTick(() => {
    bottomEl.value?.scrollIntoView({ behavior: 'smooth' })
  })
}

// 消息变化时滚动
watch(() => store.messages.length, () => scrollToBottom())

defineExpose({ sendMessage })
</script>

<style scoped>
.chat-panel {
  display: flex; flex-direction: column; height: 100%; overflow: hidden;
}

/* ── 消息列表 ── */
.messages {
  flex: 1; overflow-y: auto; padding: 16px;
  display: flex; flex-direction: column; gap: 16px;
}
.message { display: flex; }

/* 用户消息 */
.msg-user { display: flex; gap: 8px; align-items: flex-start; justify-content: flex-end; width: 100%; }
.user-bubble {
  background: #1d4ed8; color: white; padding: 10px 14px;
  border-radius: 16px 16px 4px 16px; max-width: 80%; font-size: 14px; line-height: 1.5;
}
.msg-avatar { width: 32px; height: 32px; border-radius: 50%; display: flex; align-items: center; justify-content: center; font-size: 16px; flex-shrink: 0; }
.user-avatar { background: #1e40af; }
.agent-avatar { background: #334155; }

/* Agent 消息 */
.msg-assistant { display: flex; gap: 8px; align-items: flex-start; }
.msg-content { max-width: 85%; }

/* 执行步骤 */
.msg-steps {
  background: #1e293b; border: 1px solid #334155; border-radius: 8px;
  padding: 10px 14px; margin-bottom: 8px; display: flex; flex-direction: column; gap: 6px;
}
.step-item { display: flex; align-items: center; gap: 8px; font-size: 13px; color: #94a3b8; }
.step-item.running { color: #3b82f6; }
.step-item.completed { color: #22c55e; }
.step-item.failed { color: #ef4444; }
.step-icon { width: 16px; text-align: center; font-size: 12px; }
.step-agent {
  font-size: 11px; background: #334155; padding: 1px 6px; border-radius: 4px;
  font-family: monospace; flex-shrink: 0;
}
.step-desc { flex: 1; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.step-time { font-size: 11px; color: #64748b; flex-shrink: 0; }

/* 澄清区域 */
.clarification-box {
  background: #1e293b; border: 1px solid #f59e0b; border-radius: 8px;
  padding: 12px 16px; margin-bottom: 8px;
}
.clarification-box p { margin: 0 0 10px; font-size: 14px; color: #fbbf24; white-space: pre-line; }
.clarification-options { display: flex; flex-wrap: wrap; gap: 6px; }
.clarify-btn {
  background: #334155; border: 1px solid #475569; color: #e2e8f0;
  padding: 6px 12px; border-radius: 16px; font-size: 12px; cursor: pointer;
}
.clarify-btn:hover { background: #f59e0b; color: #0f172a; border-color: #f59e0b; }

/* 报告渲染 */
.msg-report { font-size: 14px; line-height: 1.7; color: #e2e8f0; }
.msg-report.streaming { color: #94a3b8; font-style: italic; }

/* 输入区 */
.input-area {
  padding: 12px 16px; border-top: 1px solid #334155; background: #1e293b;
  display: flex; gap: 8px; align-items: flex-end;
}
.input-box {
  flex: 1; background: #0f172a; border: 1px solid #334155; color: #e2e8f0;
  padding: 10px 14px; border-radius: 8px; font-size: 14px; resize: none;
  outline: none; font-family: inherit; line-height: 1.5;
}
.input-box:focus { border-color: #3b82f6; }
.input-box:disabled { opacity: 0.5; }
.send-btn {
  background: #3b82f6; color: white; border: none;
  padding: 10px 20px; border-radius: 8px; font-size: 14px; cursor: pointer;
  white-space: nowrap; transition: background 0.2s;
}
.send-btn:hover:not(:disabled) { background: #2563eb; }
.send-btn:disabled { opacity: 0.5; cursor: not-allowed; }

/* 打字动画 */
.typing-indicator {
  display: flex; gap: 4px; padding: 8px 0;
}
.typing-indicator span {
  width: 8px; height: 8px; border-radius: 50%; background: #64748b;
  animation: bounce 1.4s infinite ease-in-out both;
}
.typing-indicator span:nth-child(1) { animation-delay: -0.32s; }
.typing-indicator span:nth-child(2) { animation-delay: -0.16s; }
@keyframes bounce {
  0%, 80%, 100% { transform: scale(0); }
  40% { transform: scale(1); }
}
</style>
