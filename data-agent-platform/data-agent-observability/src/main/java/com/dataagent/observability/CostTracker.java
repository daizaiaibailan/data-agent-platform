package com.dataagent.observability;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 成本追踪器 — 实时监控 LLM API 花费
 * <p>
 * 功能：
 * 1. 实时累计每次 API 调用的费用
 * 2. 按模型/Agent/会话维度统计
 * 3. 预算告警（日预算/月预算超限时打印日志）
 * <p>
 * 模型单价（USD / 1M tokens）：
 * ┌──────────────────────┬──────────┬──────────┐
 * │ 模型                 │ Prompt   │ Response │
 * ├──────────────────────┼──────────┼──────────┤
 * │ gpt-4o               │ $2.50    │ $10.00   │
 * │ gpt-4o-mini          │ $0.15    │ $0.60    │
 * │ claude-3.5-sonnet    │ $3.00    │ $15.00   │
 * │ claude-3-haiku       │ $0.25    │ $1.25    │
 * └──────────────────────┴──────────┴──────────┘
 */
@Slf4j
@Component
public class CostTracker {

    // ──── 模型单价表（美元 / 100万 tokens） ────
    private static final Map<String, BigDecimal> PROMPT_PRICE = Map.of(
            "gpt-4o", new BigDecimal("2.50"),
            "gpt-4o-mini", new BigDecimal("0.15"),
            "claude-3-5-sonnet-20241022", new BigDecimal("3.00"),
            "claude-3-haiku-20240307", new BigDecimal("0.25")
    );

    private static final Map<String, BigDecimal> COMPLETION_PRICE = Map.of(
            "gpt-4o", new BigDecimal("10.00"),
            "gpt-4o-mini", new BigDecimal("0.60"),
            "claude-3-5-sonnet-20241022", new BigDecimal("15.00"),
            "claude-3-haiku-20240307", new BigDecimal("1.25")
    );

    private static final BigDecimal DEFAULT_PRICE = new BigDecimal("5.00");

    // ──── 累计统计 ────

    /** 总花费（美分） */
    private final AtomicLong totalCostCents = new AtomicLong(0);

    /** 今日花费（美分） */
    private final AtomicLong todayCostCents = new AtomicLong(0);

    /** 总 Token 数 */
    private final AtomicLong totalPromptTokens = new AtomicLong(0);
    private final AtomicLong totalCompletionTokens = new AtomicLong(0);

    /** 总调用次数 */
    private final AtomicLong totalCalls = new AtomicLong(0);

    /** 各模型的调用次数和花费 */
    private final Map<String, AtomicLong> callsByModel = new ConcurrentHashMap<>();
    private final Map<String, AtomicLong> costByModel = new ConcurrentHashMap<>();

    /** 今日重置时间 */
    private volatile Instant todayResetAt;

    /** 日预算（美分），默认 $10/天 */
    private long dailyBudgetCents = 1000;

    @PostConstruct
    void init() {
        todayResetAt = Instant.now();
        log.info("成本追踪器初始化完成。日预算: ${}", dailyBudgetCents / 100.0);
    }

    /**
     * 计算单次 LLM 调用的花费（美分）
     * <p>
     * 公式：cost_cents = (prompt_tokens / 1_000_000 * prompt_price
     *                    + completion_tokens / 1_000_000 * completion_price) * 100
     *
     * @param model            模型名称
     * @param promptTokens     Prompt Token 数
     * @param completionTokens 生成 Token 数
     * @return 花费（美分）
     */
    public int calculateCostCents(String model, int promptTokens, int completionTokens) {
        BigDecimal promptPrice = PROMPT_PRICE.getOrDefault(model, DEFAULT_PRICE);
        BigDecimal completionPrice = COMPLETION_PRICE.getOrDefault(model, DEFAULT_PRICE);

        BigDecimal promptCost = promptPrice
                .multiply(BigDecimal.valueOf(promptTokens))
                .divide(BigDecimal.valueOf(1_000_000), 10, RoundingMode.HALF_UP);

        BigDecimal completionCost = completionPrice
                .multiply(BigDecimal.valueOf(completionTokens))
                .divide(BigDecimal.valueOf(1_000_000), 10, RoundingMode.HALF_UP);

        return promptCost.add(completionCost)
                .multiply(BigDecimal.valueOf(100))
                .setScale(0, RoundingMode.HALF_UP)
                .intValue();
    }

    /**
     * 记录一次 LLM 调用
     *
     * @param model            模型名称
     * @param promptTokens     Prompt Token 数
     * @param completionTokens 生成 Token 数
     * @return 本次调用花费（美分）
     */
    public int recordCall(String model, int promptTokens, int completionTokens) {
        int cost = calculateCostCents(model, promptTokens, completionTokens);

        // 更新累计值
        totalCostCents.addAndGet(cost);
        todayCostCents.addAndGet(cost);
        totalPromptTokens.addAndGet(promptTokens);
        totalCompletionTokens.addAndGet(completionTokens);
        totalCalls.incrementAndGet();

        // 按模型统计
        callsByModel.computeIfAbsent(model, k -> new AtomicLong(0)).incrementAndGet();
        costByModel.computeIfAbsent(model, k -> new AtomicLong(0)).addAndGet(cost);

        // 预算检查
        checkBudget();

        // 重置今日统计（跨天时）
        if (Duration.between(todayResetAt, Instant.now()).toHours() >= 24) {
            resetToday();
        }

        if (totalCalls.get() % 100 == 0) {
            log.info("成本统计 — 总调用: {}, 总花费: ${}, 今日: ${}",
                    totalCalls.get(),
                    totalCostCents.get() / 100.0,
                    todayCostCents.get() / 100.0);
        }

        return cost;
    }

    /** 预算告警 */
    private void checkBudget() {
        long today = todayCostCents.get();

        if (today > dailyBudgetCents * 0.8 && today <= dailyBudgetCents) {
            log.warn("⚠️ 日预算使用 80%：${}/日预算${}",
                    today / 100.0, dailyBudgetCents / 100.0);
        }
        if (today > dailyBudgetCents) {
            log.error("🚨 超日预算！${} / ${}",
                    today / 100.0, dailyBudgetCents / 100.0);
        }
    }

    /** 重置今日统计 */
    private synchronized void resetToday() {
        if (Duration.between(todayResetAt, Instant.now()).toHours() < 24) return;
        todayCostCents.set(0);
        todayResetAt = Instant.now();
    }

    // ──── 查询接口 ────

    /** 总花费（美分） */
    public long getTotalCostCents() { return totalCostCents.get(); }

    /** 今日花费（美分） */
    public long getTodayCostCents() { return todayCostCents.get(); }

    /** 总调用次数 */
    public long getTotalCalls() { return totalCalls.get(); }

    /** 获取统计摘要 */
    public Map<String, Object> getStats() {
        return Map.of(
                "totalCalls", totalCalls.get(),
                "totalCostCents", totalCostCents.get(),
                "todayCostCents", todayCostCents.get(),
                "totalPromptTokens", totalPromptTokens.get(),
                "totalCompletionTokens", totalCompletionTokens.get(),
                "avgCostPerCall", totalCalls.get() > 0
                        ? totalCostCents.get() / (double) totalCalls.get() : 0,
                "callsByModel", callsByModel,
                "costByModel", costByModel
        );
    }
}
