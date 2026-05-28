<template>
  <!--
    报告查看器 — Markdown 渲染 + 代码高亮
    <p>
    使用 marked 库将 Markdown 转为 HTML，
    使用 highlight.js 对代码块进行语法高亮。
    <p>
    渲染的内容已经过 DOMPurify 消毒，防止 XSS 攻击。
  -->
  <div class="report-viewer">
    <div class="report-content markdown-body" v-html="renderedHtml"></div>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { marked } from 'marked'
import hljs from 'highlight.js'
import DOMPurify from 'dompurify'
import 'highlight.js/styles/github-dark.css'

const props = defineProps({
  content: { type: String, required: true }
})

// 配置 marked：代码高亮
marked.setOptions({
  highlight: function(code, lang) {
    if (lang && hljs.getLanguage(lang)) {
      return hljs.highlight(code, { language: lang }).value
    }
    return hljs.highlightAuto(code).value
  },
  breaks: true,
  gfm: true
})

// 渲染 + 消毒
const renderedHtml = computed(() => {
  if (!props.content) return ''
  const html = marked.parse(props.content)
  return DOMPurify.sanitize(html)
})
</script>

<style scoped>
.report-viewer { padding: 0; }

/* ── Markdown 样式 ── */
:deep(.markdown-body) {
  font-size: 14px; line-height: 1.8; color: #e2e8f0;
  max-width: 800px;
}
:deep(.markdown-body h1) { font-size: 22px; color: #f1f5f9; border-bottom: 1px solid #334155; padding-bottom: 8px; margin: 24px 0 12px; }
:deep(.markdown-body h2) { font-size: 18px; color: #f1f5f9; margin: 20px 0 10px; padding-bottom: 6px; border-bottom: 1px solid #1e293b; }
:deep(.markdown-body h3) { font-size: 15px; color: #e2e8f0; margin: 16px 0 8px; }
:deep(.markdown-body p) { margin: 8px 0; }
:deep(.markdown-body strong) { color: #fbbf24; }

/* 表格 */
:deep(.markdown-body table) {
  width: 100%; border-collapse: collapse; margin: 12px 0;
  font-size: 13px;
}
:deep(.markdown-body th) {
  background: #1e293b; padding: 8px 12px; text-align: left;
  border: 1px solid #334155; font-weight: 600; color: #94a3b8;
}
:deep(.markdown-body td) {
  padding: 8px 12px; border: 1px solid #1e293b;
}
:deep(.markdown-body tr:nth-child(even) td) { background: #0f172a; }

/* 代码块 */
:deep(.markdown-body pre) {
  background: #0d1117; border: 1px solid #30363d; border-radius: 6px;
  padding: 16px; overflow-x: auto; font-size: 13px; line-height: 1.5;
}
:deep(.markdown-body code) {
  font-family: 'JetBrains Mono', 'Fira Code', monospace;
  font-size: 13px;
}
:deep(.markdown-body pre code) { background: none; padding: 0; }

/* 列表 */
:deep(.markdown-body ul), :deep(.markdown-body ol) { padding-left: 24px; margin: 8px 0; }
:deep(.markdown-body li) { margin: 4px 0; }

/* 引用块 */
:deep(.markdown-body blockquote) {
  border-left: 3px solid #3b82f6; padding: 4px 16px;
  margin: 12px 0; color: #94a3b8; background: #1e293b; border-radius: 0 6px 6px 0;
}

/* 链接 */
:deep(.markdown-body a) { color: #3b82f6; text-decoration: none; }
:deep(.markdown-body a:hover) { text-decoration: underline; }
</style>
