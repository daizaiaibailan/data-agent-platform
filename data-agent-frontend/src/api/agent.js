/**
 * Agent API 客户端 — 封装与后端的所有通信
 * <p>
 * 两种通信方式：
 * 1. SSE（Server-Sent Events）：流式分析，实时推送进度
 * 2. HTTP POST：同步分析，等待完成后返回
 */
const API_BASE = '/api/v1'

/**
 * 创建 SSE 连接，接收流式分析结果
 * <p>
 * 使用 EventSource API，浏览器内置 SSE 支持。
 * 事件类型 `message` 在服务端 `data:` 行触发。
 *
 * @param {Object} request - 分析请求 { query, userId, sessionId, maxRows }
 * @param {Function} onEvent - 每收到一个事件时回调
 * @param {Function} onError - 连接出错时回调
 * @param {Function} onDone - 连接关闭时回调
 * @returns {EventSource} SSE 连接对象（可用于关闭连接）
 */
export function analyzeStream(request, { onEvent, onError, onDone }) {
  // ── 1. 使用 fetch POST 启动分析，返回 ReadableStream ──
  //    （EventSource 只支持 GET，所以用 fetch + 手动解析 SSE）
  const controller = new AbortController()

  fetch(`${API_BASE}/analyze/stream`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      'Accept': 'text/event-stream'
    },
    body: JSON.stringify({
      query: request.query,
      userId: request.userId || 'anonymous',
      sessionId: request.sessionId || '',
      maxRows: request.maxRows || 100,
      stream: true
    }),
    signal: controller.signal
  })
    .then(async response => {
      if (!response.ok) {
        const err = await response.text()
        onError(new Error(`HTTP ${response.status}: ${err}`))
        return
      }

      // ── 2. 逐行读取 SSE 流 ──
      const reader = response.body.getReader()
      const decoder = new TextDecoder()
      let buffer = ''

      while (true) {
        const { done, value } = await reader.read()
        if (done) {
          onDone()
          break
        }

        buffer += decoder.decode(value, { stream: true })

        // 按行分割，处理 SSE 格式
        const lines = buffer.split('\n')
        buffer = lines.pop() || '' // 最后一行可能不完整，保留

        for (const line of lines) {
          if (line.startsWith('data:')) {
            const jsonStr = line.substring(5).trim()
            if (jsonStr) {
              try {
                const eventData = JSON.parse(jsonStr)
                onEvent(eventData)
              } catch (e) {
                console.warn('SSE JSON 解析失败:', jsonStr, e)
              }
            }
          }
        }
      }
    })
    .catch(err => {
      if (err.name !== 'AbortError') {
        onError(err)
      }
    })

  // 返回取消函数
  return {
    cancel: () => controller.abort()
  }
}

/**
 * 同步分析（等待完成后返回）
 */
export async function analyzeSync(request) {
  const response = await fetch(`${API_BASE}/analyze`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      query: request.query,
      userId: request.userId || 'anonymous',
      sessionId: request.sessionId,
      maxRows: request.maxRows || 100,
      stream: false
    })
  })

  if (!response.ok) {
    const err = await response.text()
    throw new Error(`分析失败: ${err}`)
  }
  return response.json()
}

/**
 * 健康检查
 */
export async function healthCheck() {
  const res = await fetch(`${API_BASE}/health`)
  return res.json()
}
