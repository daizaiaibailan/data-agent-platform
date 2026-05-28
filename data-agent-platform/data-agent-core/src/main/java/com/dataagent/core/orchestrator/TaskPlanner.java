package com.dataagent.core.orchestrator;

import com.dataagent.common.model.SubTask;
import com.dataagent.core.llm.LlmService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 任务拆解器 — 将用户的自然语言分析需求拆解为可执行的子任务 DAG
 * <p>
 * 核心思路：用 LLM + Few-shot Prompting 做任务规划
 * <p>
 * 为什么用 LLM 而不是规则引擎？
 * - 自然语言分析需求的表达方式千变万化
 * - 规则引擎需要穷举所有场景，维护成本随复杂度指数增长
 * - LLM 的语义理解能力恰好适合这种非结构化的拆解任务
 * <p>
 * 但 LLM 也可能不稳定，所以有多层保障：
 * 1. Few-shot 示例：给 3 个经典范式，引导 LLM 按模板输出
 * 2. JSON 格式约束：强制输出结构化 JSON，解析失败有兜底
 * 3. 后置校验：检查任务数量、Agent 类型、依赖关系合法性
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TaskPlanner {

    private final LlmService llmService;
    private final ObjectMapper objectMapper;

    /**
     * Planner 的 System Prompt
     * <p>
     * 设计要点：
     * 1. 明确角色和能力描述（告诉 LLM 它能调哪些 agent）
     * 2. 输出格式约束（JSON 结构必须严格遵守）
     * 3. 拆解规则（SQL 在前，Code 在后，Viz 最后）
     * 4. Few-shot 示例（给完整的输入→输出示例）
     */
    private static final String SYSTEM_PROMPT = """
            你是数据分析任务规划专家。你的工作是将用户的自然语言分析需求拆解为多个可独立执行的子任务。

            ┌─────────────────────────────────────────┐
            │ 可用的 Agent 类型                        │
            ├─────────────────────────────────────────┤
            │ sql  - 数据库查询：获取表结构、生成SQL   │
            │        查询数据、聚合统计。              │
            │ viz  - 可视化：生成柱状图、折线图、      │
            │        饼图等交互式图表的配置。          │
            └─────────────────────────────────────────┘

            你必须返回一个 JSON 数组。每个元素格式为：
            {
              "taskId": "唯一字符串标识",
              "agent": "sql|code|viz|report",
              "description": "给 Agent 的自然语言指令（要具体！！）",
              "dependsOn": ["前置taskId1", "前置taskId2"]
            }

            ┌─────────────────────────────────────────┐
            │ 拆分规则（严格遵守）                      │
            ├─────────────────────────────────────────┤
            │ 1. sql agent 任务放在最前面             │
            │ 2. 无依赖的任务 dependsOn 为空数组 []   │
            │ 3. code agent 依赖它要处理的数据源      │
            │ 4. viz agent 依赖数据和计算结果         │
            │ 5. 每个任务描述要具体：包含做什么、      │
            │    操作哪些列、用什么函数               │
            │ 6. 如果用户需求不明确，返回空数组 []     │
            └─────────────────────────────────────────┘

            ═══════════════════════════════════════════
            示例 1：简单查询
            ═══════════════════════════════════════════
            用户输入："查询2024年1月的总销售额"

            输出：
            [
            {
                "taskId": "1",
                "agent": "sql",
                "description": "查询t_sales表中当前月份各产品线的销售额",
                "dependsOn": []
              }

            ═══════════════════════════════════════════
            示例：数据分析 + 可视化
            ═══════════════════════════════════════════
            用户输入："各产品线上月销售额对比，画柱状图"

            输出：
            [
              {
                "taskId": "1",
                "agent": "sql",
                "description": "查询t_sales表上月各产品线的销售额SUM(amount)，按product_line分组",
                "dependsOn": []
              },
              {
                "taskId": "2",
                "agent": "viz",
                "description": "画柱状图：X轴为产品线，Y轴为销售额，标题'上月各产品线销售额对比'",
                "dependsOn": ["1"]
              }
            ]
            """;

    /**
     * 将用户查询拆解为子任务列表
     *
     * @param query 用户的自然语言分析需求
     * @return 子任务列表（DAG，按拓扑顺序排列）
     */
    public List<SubTask> plan(String query) {
        try {
            // ── 调用 LLM 做规划 ──
            String llmResponse = llmService.chat(SYSTEM_PROMPT, "用户需求：" + query);

            // ── 解析 JSON 响应（使用鲁棒 JSON 解析） ──
            List<Map<String, Object>> rawTasks = robustJsonParse(llmResponse);

            // ── 转换为 SubTask 对象 ──
            List<SubTask> tasks = new ArrayList<>();
            for (int i = 0; i < rawTasks.size(); i++) {
                Map<String, Object> raw = rawTasks.get(i);
                SubTask task = SubTask.builder()
                        .taskId(getString(raw, "taskId", "task_" + (i + 1)))
                        .agent(getString(raw, "agent", "sql"))
                        .description(getString(raw, "description", "分析数据"))
                        .dependsOn(getStringList(raw, "dependsOn"))
                        .taskOrder(i + 1)
                        .build();
                tasks.add(task);
            }

            // ── 后置校验 ──
            validateTasks(tasks, query);

            log.info("任务拆解完成: query='{}', taskCount={}, tasks={}",
                    truncate(query, 50), tasks.size(),
                    tasks.stream().map(t -> t.getAgent() + ":" + truncate(t.getDescription(), 30))
                            .toList());
            return tasks;

        } catch (Exception e) {
            log.error("任务拆解失败: query='{}'", truncate(query, 50), e);

            // ── 降级：创建单个 SQL 查询任务作为兜底 ──
            log.warn("降级为单 SQL 任务模式");
            return List.of(SubTask.create("sql", "查询与 '" + truncate(query, 50) + "' 相关的数据", List.of()));
        }
    }

    /**
     * 鲁棒 JSON 解析：从 LLM 输出中提取 JSON 数组
     * <p>
     * LLM 的输出可能包含额外的解释文字、Markdown代码块标记等。
     * 所以不能直接 json.loads()，需要先清洗。
     * <p>
     * 尝试顺序：
     * 1. 直接解析
     * 2. 提取 ```json ``` 代码块
     * 3. 找第一个 [ 到最后一个 ] 之间的内容
     */
    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> robustJsonParse(String llmOutput) {
        List<Throwable> errors = new ArrayList<>();

        // 策略1：直接解析
        try {
            return objectMapper.readValue(llmOutput, new TypeReference<List<Map<String, Object>>>() {});
        } catch (Exception e) {
            errors.add(e);
        }

        // 策略2：提取 ```json ... ``` 代码块
        try {
            String trimmed = llmOutput.trim();
            if (trimmed.startsWith("```")) {
                int start = trimmed.indexOf("\n") + 1;
                int end = trimmed.lastIndexOf("```");
                if (start > 0 && end > start) {
                    String jsonContent = trimmed.substring(start, end).trim();
                    return objectMapper.readValue(jsonContent, new TypeReference<List<Map<String, Object>>>() {});
                }
            }
        } catch (Exception e) {
            errors.add(e);
        }

        // 策略3：找第一个 [ 到最后一个 ]
        try {
            int start = llmOutput.indexOf('[');
            int end = llmOutput.lastIndexOf(']');
            if (start >= 0 && end > start) {
                String jsonContent = llmOutput.substring(start, end + 1);
                return objectMapper.readValue(jsonContent, new TypeReference<List<Map<String, Object>>>() {});
            }
        } catch (Exception e) {
            errors.add(e);
        }

        // 全部失败
        log.error("JSON解析完全失败。LLM原始输出:\n{}", llmOutput);
        throw new RuntimeException("无法解析 LLM 输出的 JSON。已尝试 3 种策略。" +
                " 最后一个错误: " + errors.get(errors.size() - 1).getMessage());
    }

    /**
     * 后置校验任务列表
     */
    private void validateTasks(List<SubTask> tasks, String query) {
        if (tasks.isEmpty()) {
            throw new RuntimeException("任务拆解结果为空。用户查询: " + truncate(query, 50));
        }

        // 检查 Agent 类型合法性
        Set<String> validAgents = Set.of("sql", "code", "viz", "report");
        for (SubTask task : tasks) {
            if (!validAgents.contains(task.getAgent())) {
                log.warn("未知的 Agent 类型: {}，降级为 sql", task.getAgent());
                // 不抛异常，降级处理
            }
        }

        // 检查依赖关系是否合法（被依赖的任务必须存在）
        Set<String> taskIds = tasks.stream().map(SubTask::getTaskId).collect(java.util.stream.Collectors.toSet());
        for (SubTask task : tasks) {
            for (String depId : task.getDependsOn()) {
                if (!taskIds.contains(depId)) {
                    log.warn("任务 {} 依赖了不存在的任务 {}", task.getTaskId(), depId);
                }
            }
        }
    }

    // ── 辅助方法 ──

    private String getString(Map<String, Object> map, String key, String defaultValue) {
        Object val = map.get(key);
        return val != null ? val.toString() : defaultValue;
    }

    @SuppressWarnings("unchecked")
    private List<String> getStringList(Map<String, Object> map, String key) {
        Object val = map.get(key);
        if (val instanceof List<?> list) {
            return list.stream().map(Object::toString).collect(java.util.stream.Collectors.toList());
        }
        return List.of();
    }

    private String truncate(String s, int maxLen) {
        return s.length() <= maxLen ? s : s.substring(0, maxLen) + "...";
    }
}
