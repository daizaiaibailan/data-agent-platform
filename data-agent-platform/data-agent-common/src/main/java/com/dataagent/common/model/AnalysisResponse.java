package com.dataagent.common.model;

import lombok.Builder;

import java.util.List;
import java.util.Map;

/**
 * 分析响应 — 返回给前端的结果
 * <p>
 * 包含报告文本、图表、执行步骤、成本耗时等完整信息。
 */
@Builder
public record AnalysisResponse(

        /** 会话ID */
        String sessionId,

        /** 
         * 会话状态
         * "completed" - 分析完成
         * "failed" - 分析失败
         * "clarification_needed" - 需要追问
         */
        String status,

        /** 当 status = "clarification_needed" 时的追问文本 */
        String clarificationQuestion,

        /** 
         * 分析报告（Markdown 格式）
         * 包含核心结论、关键指标表格、详细分析、业务建议
         */
        String answer,

        /** 生成的图表列表 */
        List<ChartData> charts,

        /** 执行步骤列表（用于前端展示执行过程） */
        List<Map<String, Object>> executionSteps,

        /** 成本明细 */
        CostBreakdown cost,

        /** 耗时信息 */
        DurationInfo duration
) {

    /**
     * 图表数据
     */
    @Builder
    public record ChartData(
            String chartId,
            String title,
            String chartType,     // bar / line / pie / scatter
            String plotlyJson,    // Plotly Figure JSON，前端用 Plotly.react() 渲染
            String insight        // 图表解读文字
    ) {}

    /**
     * 成本明细
     */
    @Builder
    public record CostBreakdown(
            /** 总花费（美分） */
            int totalCents,
            /** Prompt Token 总数 */
            int promptTokens,
            /** 生成 Token 总数 */
            int completionTokens,
            /** 各 Agent 的花费明细 */
            Map<String, Integer> costByAgent
    ) {}

    /**
     * 耗时信息
     */
    @Builder
    public record DurationInfo(
            /** 总耗时（毫秒） */
            long totalMs,
            /** 规划阶段耗时 */
            long planningMs,
            /** 执行阶段耗时 */
            long executionMs,
            /** 汇总阶段耗时 */
            long mergingMs
    ) {}
}
