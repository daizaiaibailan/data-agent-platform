package com.dataagent.core.agent;

import com.dataagent.common.model.SubTask;
import com.dataagent.core.llm.LlmService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 图表生成 Agent — 根据数据推荐图表类型并生成 Plotly JSON 配置
 * <p>
 * 前端用 ECharts 渲染，这里后端生成的是 Plotly JSON，
 * 前端 ChartPanel.vue 会自动转换。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VisualizationAgent implements Agent {

    private final LlmService llmService;
    private final ObjectMapper objectMapper;

    @Override
    public String getType() {
        return "viz";
    }

    private static final String SYSTEM_PROMPT = """
            你是数据可视化专家。根据提供的数据和用户需求，生成 ECharts 图表配置。

            返回格式（只返回JSON，不要任何解释）：
            {
              "chart_type": "bar|line|pie",
              "title": "图表标题",
              "x_data": ["分类1", "分类2", ...],
              "series": [
                {"name": "系列名", "data": [值1, 值2, ...], "type": "bar"}
              ]
            }
            """;

    @Override
    public Map<String, Object> execute(SubTask task, Map<String, Object> inputData) {
        task.markStarted();
        log.info("Viz Agent 开始执行: taskId={}", task.getTaskId());

        try {
            // 从前置任务收集数据
            Map<String, Object> allData = new LinkedHashMap<>();
            for (var entry : inputData.entrySet()) {
                Object val = entry.getValue();
                if (val instanceof Map m && m.containsKey("data")) {
                    allData.put(entry.getKey(), m.get("data"));
                } else {
                    allData.put(entry.getKey(), val);
                }
            }

            String prompt = "用户需求：" + task.getDescription() +
                    "\n数据：" + objectMapper.writeValueAsString(allData);

            String llmResponse = llmService.chat(SYSTEM_PROMPT, prompt);

            // 提取 JSON
            Map<String, Object> chartConfig = extractJson(llmResponse);

            task.markCompleted(chartConfig);
            return Map.of("success", true, "data", chartConfig,
                    "chart_type", chartConfig.getOrDefault("chart_type", "bar"),
                    "title", chartConfig.getOrDefault("title", "图表"));

        } catch (Exception e) {
            log.error("Viz Agent 执行失败: taskId={}", task.getTaskId(), e);
            task.markFailed(e.getMessage());
            return Map.of("success", false, "error", e.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> extractJson(String llmOutput) {
        try {
            return objectMapper.readValue(llmOutput, Map.class);
        } catch (Exception e1) {
            int s = llmOutput.indexOf('{');
            int e = llmOutput.lastIndexOf('}');
            if (s >= 0 && e > s) {
                try {
                    return objectMapper.readValue(llmOutput.substring(s, e + 1), Map.class);
                } catch (Exception ignored) {}
            }
            return Map.of("chart_type", "bar", "title", "图表", "x_data", List.of(), "series", List.of());
        }
    }
}
