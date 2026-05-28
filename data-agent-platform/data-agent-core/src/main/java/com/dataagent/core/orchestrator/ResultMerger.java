package com.dataagent.core.orchestrator;

import com.dataagent.common.model.SubTask;
import com.dataagent.common.model.SupervisorState;
import com.dataagent.common.model.TaskStatus;
import com.dataagent.core.llm.LlmService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 结果汇总器 — 将 Agent 执行结果转为用户可读的 Markdown 报告
 * <p>
 * 核心原则：报告面向业务用户，不应暴露 SQL/数据摘要等技术细节。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ResultMerger {

    private final LlmService llmService;
    private final ObjectMapper objectMapper;

    private static final String MERGE_PROMPT = """
            你是数据分析师。根据以下查询结果生成简洁的 Markdown 报告。

            【要求】
            1. 用自然语言描述数据发现，不要展示 SQL 或原始 JSON
            2. 所有数字直接引用查询结果，不要编造
            3. 如果数据不足以得出结论，说"数据不足"
            4. 结构清晰：先用一句话概括结论，再展开细节

            报告格式：
            ## 核心结论
            （1-2句概括）

            ## 详细数据
            （列出关键数据，用表格或要点）

            ## 分析建议（可选）
            （1-2条简要建议）
            """;

    public String merge(SupervisorState state) {
        try {
            // 收集所有已完成任务的摘要
            String dataSummary = buildDataSummary(state);

            if (dataSummary.isBlank()) {
                return "## 分析结果\n\n暂无可用数据。";
            }

            String fullPrompt = MERGE_PROMPT + "\n\n用户问题：" + state.getUserQuery() +
                    "\n\n查询结果摘要：\n" + dataSummary;

            String report = llmService.chat("", fullPrompt);
            log.info("报告生成完成: sessionId={}, length={}", state.getSessionId(), report.length());
            return report;

        } catch (Exception e) {
            log.error("报告生成失败", e);
            return buildFallbackReport(state);
        }
    }

    /** 从任务结果中提取可读的数据摘要 */
    private String buildDataSummary(SupervisorState state) {
        StringBuilder sb = new StringBuilder();

        for (SubTask task : state.getCompletedTasks()) {
            if (task.getStatus() != TaskStatus.COMPLETED || task.getResult() == null) continue;

            Object data = task.getResult().get("data");
            Object rowCount = task.getResult().get("rowCount");

            if (data instanceof List<?> rows && !rows.isEmpty()) {
                sb.append("[").append(task.getAgent()).append(" 结果] ");
                sb.append(rowCount != null ? rowCount + " 行数据\n" : "");

                // 只展示前5行
                int limit = Math.min(rows.size(), 5);
                for (int i = 0; i < limit; i++) {
                    Object row = rows.get(i);
                    if (row instanceof Map<?, ?> m) {
                        // 过滤内部字段（_开头的）
                        Map<String, Object> cleanRow = new LinkedHashMap<>();
                        for (var entry : m.entrySet()) {
                            if (!entry.getKey().toString().startsWith("_")) {
                                cleanRow.put(entry.getKey().toString(), entry.getValue());
                            }
                        }
                        sb.append("  ").append(cleanRow).append("\n");
                    }
                }
                if (rows.size() > 5) sb.append("  ... 还有 " + (rows.size() - 5) + " 行\n");
                sb.append("\n");
            } else if (data instanceof Map<?, ?> m) {
                sb.append("[").append(task.getAgent()).append(" 结果]\n");
                for (var entry : m.entrySet()) {
                    if (!entry.getKey().toString().startsWith("_")) {
                        sb.append("  ").append(entry.getKey()).append(": ")
                          .append(entry.getValue()).append("\n");
                    }
                }
                sb.append("\n");
            }
        }
        return sb.toString();
    }

    private String buildFallbackReport(SupervisorState state) {
        return "## 分析结果\n\n" + buildDataSummary(state);
    }
}
