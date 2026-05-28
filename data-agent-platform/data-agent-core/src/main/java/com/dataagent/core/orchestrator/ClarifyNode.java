package com.dataagent.core.orchestrator;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 需求澄清器 — 判断用户的分析需求是否足够明确
 * <p>
 * 设计理念：宁可反问，不要瞎猜
 * <p>
 * 判断维度（每项缺失扣分，扣满 50 分就追问）：
 * 1. 时间维度（30分）：有明确的时间范围吗？
 * 2. 指标维度（30分）：用户要分析什么指标？
 * 3. 分析维度（20分）：按什么分组？按产品？按区域？按时间？
 * 4. 指代清晰度（20分）：有没有模糊的指代词（"那个""这个"）？
 */
@Slf4j
@Component
public class ClarifyNode {

    /** 需要追问的阈值（满分 100） */
    private static final int CLARIFY_THRESHOLD = 50;

    /**
     * 检查用户需求是否需要追问
     *
     * @param query 用户自然语言输入
     * @return 澄清结果
     */
    public ClarifyResult check(String query) {
        if (query == null || query.isBlank()) {
            return ClarifyResult.needsClarification("请输入你想分析的问题", List.of());
        }

        int score = 0;
        List<String> missingDimensions = new ArrayList<>();

        // ── 1. 时间维度（30分） ──
        if (!hasTimeDimension(query)) {
            score += 30;
            missingDimensions.add("时间范围（如：本月/上季度/2024年/最近30天）");
        }

        // ── 2. 指标维度（30分） ──
        if (!hasMetricDimension(query)) {
            score += 30;
            missingDimensions.add("分析指标（如：销售额/订单数/增长率/客单价）");
        }

        // ── 3. 分析维度（20分） ──
        if (!hasGroupByDimension(query)) {
            score += 20;
            missingDimensions.add("分析维度（如：按产品/按区域/按时间/按渠道）");
        }

        // ── 4. 指代清晰度（20分） ──
        if (hasAmbiguousReference(query)) {
            score += 20;
            missingDimensions.add("请具体说明实体名称（避免'那个''这个'）");
        }

        if (score >= CLARIFY_THRESHOLD) {
            String question = buildClarifyQuestion(missingDimensions);
            return ClarifyResult.needsClarification(question, buildOptions(missingDimensions));
        }

        return ClarifyResult.clear();
    }

    // ──── 检测方法 ────

    /** 是否有时间维度 */
    private boolean hasTimeDimension(String query) {
        return containsAny(query,
                "今天", "昨天", "本周", "上周", "本月", "上月", "本季度", "上季度",
                "今年", "去年", "最近", "近日", "近期", "近",
                "\\d{4}年", "\\d{4}-\\d{2}", "Q[1-4]", "季度",
                "1月", "2月", "3月", "4月", "5月", "6月",
                "7月", "8月", "9月", "10月", "11月", "12月");
    }

    /** 是否有分析指标 */
    private boolean hasMetricDimension(String query) {
        return containsAny(query,
                "额", "量", "数", "率", "价", "比", "均", "成本", "利润", "收入",
                "排名", "TOP", "订单", "客户", "用户数", "转化",
                "SUM", "COUNT", "AVG", "MAX", "MIN", "总", "平均");
    }

    /** 是否指定了分组维度 */
    private boolean hasGroupByDimension(String query) {
        return containsAny(query,
                "按", "各", "每", "分别", "分", "按照", "根据",
                "产品", "区域", "地区", "部门", "渠道", "类型", "品类");
    }

    /** 是否有模糊指代 */
    private boolean hasAmbiguousReference(String query) {
        return containsAny(query,
                "那个", "这个", "它", "该", "以上", "前面", "上次", "刚才", "之前");
    }

    // ──── 辅助方法 ────

    private boolean containsAny(String text, String... keywords) {
        for (String kw : keywords) {
            if (Pattern.compile(kw).matcher(text).find()) return true;
        }
        return false;
    }

    /** 构造追问消息 */
    private String buildClarifyQuestion(List<String> missing) {
        StringBuilder sb = new StringBuilder();
        sb.append("为了更好地分析，请补充以下信息：\n\n");
        for (String dim : missing) {
            sb.append("  • ").append(dim).append("\n");
        }
        sb.append("\n示例：\n");
        sb.append("  \"本月各产品线的销售额对比\"\n");
        sb.append("  \"2024年Q1华东区用户增长趋势\"\n");
        return sb.toString();
    }

    /** 构造可选的分析方向 */
    private List<String> buildOptions(List<String> missing) {
        List<String> options = new ArrayList<>();
        if (missing.stream().anyMatch(m -> m.contains("时间"))) {
            options.add("本月");
            options.add("本季度");
        }
        if (missing.stream().anyMatch(m -> m.contains("指标"))) {
            options.add("销售额");
            options.add("订单数");
        }
        if (missing.stream().anyMatch(m -> m.contains("维度"))) {
            options.add("按产品线");
            options.add("按区域");
        }
        return options;
    }

    /**
     * 澄清结果
     */
    public record ClarifyResult(
            boolean needsClarification,
            String question,
            List<String> options
    ) {
        public static ClarifyResult clear() {
            return new ClarifyResult(false, null, null);
        }

        public static ClarifyResult needsClarification(String question, List<String> options) {
            return new ClarifyResult(true, question, options);
        }
    }
}
