import { defineStore } from 'pinia'
import { ref, computed } from 'vue'

/**
 * Agent 状态存储 — 全局状态管理
 * <p>
 * 管理：会话信息、执行步骤、图表数据、报告内容、加载状态
 * <p>
 * 数据流：
 * SSE事件 → store.recordEvent(event) → 更新状态 → 组件自动响应
 */
export const useAgentStore = defineStore('agent', () => {

  // ──── 会话状态 ────
  /** 当前会话ID */
  const sessionId = ref('')
  /** 用户ID */
  const userId = ref('user_' + Date.now())
  /** 当前是否正在分析 */
  const isAnalyzing = ref(false)
  /** 当前阶段：idle | clarifying | planning | executing | merging | done | error */
  const phase = ref('idle')
  /** 追问问题（需求不明确时） */
  const clarificationQuestion = ref('')
  /** 追问选项列表 */
  const clarificationOptions = ref([])

  // ──── 对话消息 ────
  /** 对话历史 */
  const messages = ref([])

  // ──── 执行步骤 ────
  /** 当前执行的任务步骤列表 */
  const steps = ref([])

  // ──── 图表数据 ────
  /** 已生成的图表列表 */
  const charts = ref([])

  // ──── 报告内容 ────
  /** 生成的报告（Markdown格式） */
  const report = ref('')
  /** 报告流式片段缓存 */
  const reportChunks = ref([])

  // ──── 统计信息 ────
  /** 总花费（美分） */
  const totalCostCents = ref(0)
  /** 总耗时（毫秒） */
  const totalDurationMs = ref(0)
  /** 错误信息 */
  const error = ref('')

  // ──── 计算属性 ────
  const completedStepCount = computed(() =>
    steps.value.filter(s => s.status === 'completed').length
  )
  const totalStepCount = computed(() => steps.value.length)
  const progress = computed(() =>
    totalStepCount.value === 0 ? 0 :
      Math.round((completedStepCount.value / totalStepCount.value) * 100)
  )

  // ──── 方法 ────

  /** 开始新的分析 */
  function startAnalysis(query) {
    // 添加用户消息
    messages.value.push({ role: 'user', content: query, time: Date.now() })
    // 重置状态
    steps.value = []
    charts.value = []
    report.value = ''
    reportChunks.value = []
    error.value = ''
    clarificationQuestion.value = ''
    clarificationOptions.value = []
    isAnalyzing.value = true
    phase.value = 'planning'

    // 添加一条"分析中"的占位消息
    messages.value.push({
      role: 'assistant',
      content: '',
      time: Date.now(),
      isStreaming: true,
      steps: []
    })
  }

  /** 处理 SSE 事件 */
  function handleSSEEvent(event) {
    const { type, data } = parseEvent(event)

    switch (type) {
      case 'planning_started':
        phase.value = 'planning'
        break

      case 'planning_completed':
        phase.value = 'executing'
        // 初始化步骤列表
        if (data?.tasks) {
          steps.value = data.tasks.map(t => ({
            taskId: t.taskId,
            agent: t.agent,
            description: t.description,
            status: 'pending',
            detail: '',
            generatedCode: '',
            durationMs: 0
          }))
        }
        break

      case 'task_started':
        updateStep(data.taskId, { status: 'running' })
        break

      case 'task_progress':
        updateStep(data.taskId, {
          detail: data.detail || data.step,
          generatedCode: data.detail || ''
        })
        break

      case 'task_completed':
        updateStep(data.taskId, {
          status: 'completed',
          durationMs: data.durationMs || 0
        })
        break

      case 'task_failed':
        updateStep(data.taskId, {
          status: 'failed',
          detail: data.error || '任务执行失败'
        })
        break

      case 'report_chunk':
        reportChunks.value.push(data.chunk)
        report.value = reportChunks.value.join('')
        updateAssistantMessage(report.value)
        break

      case 'chart_ready':
        charts.value.push({
          id: data.chartId,
          title: data.title,
          type: data.chartType,
          plotlyJson: data.plotlyJson,
          insight: data.insight
        })
        break

      case 'clarification_needed':
        phase.value = 'clarifying'
        clarificationQuestion.value = data.question
        clarificationOptions.value = data.options || []
        isAnalyzing.value = false
        updateAssistantMessage(data.question, true)
        break

      case 'completed':
        phase.value = 'done'
        isAnalyzing.value = false
        totalDurationMs.value = data.totalDurationMs || 0
        totalCostCents.value = data.totalCostCents || 0
        // 标记最后一条消息不再是流式
        const lastMsg = messages.value[messages.value.length - 1]
        if (lastMsg) lastMsg.isStreaming = false
        break

      case 'error':
        phase.value = 'error'
        isAnalyzing.value = false
        error.value = data.message || '未知错误'
        updateAssistantMessage('❌ 分析过程出现错误：' + error.value, false)
        break
    }
  }

  /** 更新指定步骤的状态 */
  function updateStep(taskId, updates) {
    const step = steps.value.find(s => s.taskId === taskId)
    if (step) {
      Object.assign(step, updates)
    }
  }

  /** 更新助手的最后一条消息 */
  function updateAssistantMessage(content, forceText = false) {
    const lastMsg = messages.value[messages.value.length - 1]
    if (lastMsg && lastMsg.role === 'assistant') {
      lastMsg.content = content
      lastMsg.steps = [...steps.value]
      lastMsg.charts = [...charts.value]
      if (forceText) lastMsg.isStreaming = false
    }
  }

  /** 解析 SSE 事件字符串 */
  function parseEvent(event) {
    if (typeof event === 'string') {
      try {
        return { type: '', data: JSON.parse(event) }
      } catch {
        return { type: event, data: null }
      }
    }
    const type = event.className || event.type || ''
    return { type, data: event }
  }

  /** 清除当前会话 */
  function clearSession() {
    sessionId.value = ''
    messages.value = []
    steps.value = []
    charts.value = []
    report.value = ''
    reportChunks.value = []
    error.value = ''
    isAnalyzing.value = false
    phase.value = 'idle'
    clarificationQuestion.value = ''
    clarificationOptions.value = []
  }

  return {
    // 状态
    sessionId, userId, isAnalyzing, phase,
    messages, steps, charts, report, reportChunks,
    totalCostCents, totalDurationMs, error,
    clarificationQuestion, clarificationOptions,
    // 计算属性
    completedStepCount, totalStepCount, progress,
    // 方法
    startAnalysis, handleSSEEvent, clearSession
  }
})
