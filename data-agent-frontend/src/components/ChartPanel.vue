<template>
  <div class="chart-panel" v-if="charts.length">
    <h3 class="chart-panel-title">📊 分析图表</h3>
    <div class="chart-grid">
      <div v-for="chart in charts" :key="chart.id" class="chart-card">
        <div class="chart-header">
          <span class="chart-title">{{ chart.title || '图表' }}</span>
          <span class="chart-type">{{ chart.type || 'chart' }}</span>
        </div>
        <div :id="'chart-' + chart.id" class="chart-container"></div>
        <div v-if="chart.insight" class="chart-insight">💡 {{ chart.insight }}</div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { watch, onMounted, onBeforeUnmount, nextTick } from 'vue'
import * as echarts from 'echarts'

const props = defineProps({
  charts: { type: Array, default: () => [] }
})

const darkTheme = {
  backgroundColor: 'transparent',
  textStyle: { color: '#cbd5e1' },
  tooltip: { backgroundColor: '#1e293b', borderColor: '#334155', textStyle: { color: '#e2e8f0' } },
  legend: { textStyle: { color: '#94a3b8' }, bottom: 0 }
}

/**
 * 将后端数据转为 ECharts option
 * 支持两种格式：
 *   格式1: { chart_type, x_data, series[] }
 *   格式2: Plotly JSON { data: [{x, y, type}] }
 */
function buildOption(raw) {
  try {
    const d = typeof raw === 'string' ? JSON.parse(raw) : raw
    if (!d) { console.warn('Empty chart data'); return null }

    console.log('Building chart option from:', d)

    // 格式1：VizAgent {chart_type, x_data, series}
    if (d.x_data && d.series) {
      return {
        ...darkTheme,
        tooltip: { ...darkTheme.tooltip, trigger: 'axis' },
        legend: { ...darkTheme.legend, data: d.series.map(s => s.name) },
        grid: { left: 60, right: 30, top: 40, bottom: 40 },
        xAxis: {
          type: 'category', data: d.x_data,
          axisLabel: { color: '#64748b', fontSize: 11,
            rotate: d.x_data.length > 8 ? 45 : 0 },
          axisLine: { lineStyle: { color: '#334155' } }
        },
        yAxis: {
          type: 'value',
          axisLabel: { color: '#64748b', fontSize: 11 },
          splitLine: { lineStyle: { color: '#1e293b' } }
        },
        series: d.series.map(s => ({
          type: s.type || d.chart_type || 'bar',
          name: s.name || '',
          data: s.data || [],
          label: { show: d.x_data.length <= 8, position: 'top', color: '#94a3b8', fontSize: 10 },
          itemStyle: { borderRadius: [4, 4, 0, 0] }
        }))
      }
    }

    // 格式2：Plotly JSON
    if (d.data && Array.isArray(d.data)) {
      const series = d.data.map((trace, i) => ({
        name: trace.name || `系列${i + 1}`,
        type: trace.type || 'bar',
        data: (trace.y || trace.values || []),
        itemStyle: { borderRadius: [4, 4, 0, 0] }
      }))
      return {
        ...darkTheme,
        tooltip: { ...darkTheme.tooltip, trigger: 'axis' },
        legend: { ...darkTheme.legend, data: series.map(s => s.name) },
        grid: { left: 60, right: 30, top: 40, bottom: 40 },
        xAxis: {
          type: 'category',
          data: (d.data[0]?.x || d.data[0]?.labels || []).map(String),
          axisLabel: { color: '#64748b', fontSize: 11,
            rotate: (d.data[0]?.x?.length || 0) > 8 ? 45 : 0 },
          axisLine: { lineStyle: { color: '#334155' } }
        },
        yAxis: {
          type: 'value',
          axisLabel: { color: '#64748b', fontSize: 11 },
          splitLine: { lineStyle: { color: '#1e293b' } }
        },
        series
      }
    }

    console.warn('Unknown chart format:', d)
    return null
  } catch (e) {
    console.error('Build option failed:', e)
    return null
  }
}

// 当 charts 变化时渲染
watch(() => props.charts, async (charts) => {
  console.log('Charts changed:', charts?.length || 0)
  await nextTick()
  await nextTick() // double nextTick to ensure DOM is ready
  for (const c of (charts || [])) {
    const el = document.getElementById('chart-' + c.id)
    if (!el) { console.warn('No DOM element for chart:', c.id); continue }
    console.log('Rendering chart:', c.id, el.offsetWidth, 'x', el.offsetHeight)

    const option = buildOption(c.plotlyJson)
    if (!option) continue

    const instance = echarts.init(el)
    instance.setOption(option, true)
    window.addEventListener('resize', () => instance.resize())
  }
}, { deep: true, immediate: true })
</script>

<style scoped>
.chart-panel { padding: 0 0 24px 0; }
.chart-panel-title { font-size: 16px; margin: 0 0 16px; color: #f1f5f9; }
.chart-grid { display: flex; flex-direction: column; gap: 16px; }
.chart-card { background: #1e293b; border: 1px solid #334155; border-radius: 8px; padding: 16px; }
.chart-header { display: flex; justify-content: space-between; align-items: center; margin-bottom: 12px; }
.chart-title { font-size: 14px; font-weight: 600; color: #e2e8f0; }
.chart-type { font-size: 10px; background: #334155; padding: 2px 8px; border-radius: 4px; color: #94a3b8; text-transform: uppercase; }
.chart-container { width: 100%; height: 350px; }
.chart-insight { margin-top: 10px; padding: 8px 12px; background: #0f172a; border-radius: 6px; font-size: 12px; color: #94a3b8; }
</style>
