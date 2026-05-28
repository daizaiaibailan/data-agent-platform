package com.dataagent.core.llm;

/**
 * LLM 服务统一接口 — 抽象底层模型差异
 * <p>
 * 为什么需要这一层？
 * 1. 解耦：上层代码不需要知道底层用的是 OpenAI 还是 Anthropic
 * 2. 切换：修改配置即可更换模型，无需改业务代码
 * 3. 测试：单测时可以 Mock 这个接口，不用真的调 LLM
 * 4. 路由：LlmRouter 可以根据任务类型选择不同模型
 * <p>
 * 实现类：
 * - SpringAiLlmService：基于 Spring AI ChatClient
 * - OpenAiDirectService：直接调用 OpenAI HTTP API（备选）
 */
public interface LlmService {

    /**
     * 非流式对话 — 发送 System Prompt + User Message，返回文本响应
     * <p>
     * 这是最基础也最常用的调用方式。
     *
     * @param systemPrompt 系统提示词（角色设定 + 规则约束）
     * @param userMessage  用户消息（具体任务描述 + 数据上下文）
     * @return LLM 生成的文本响应
     */
    String chat(String systemPrompt, String userMessage);

    /**
     * 结构化输出 — 要求 LLM 返回指定类型的 JSON 对象
     * <p>
     * Spring AI 会自动将 LLM 的 JSON 响应反序列化为目标类型。
     *
     * @param systemPrompt 系统提示词
     * @param userMessage  用户消息
     * @param clazz        期望的 Java 类型（必须有无参构造函数 + getter/setter）
     * @param <T>          返回值类型
     * @return 反序列化后的对象
     */
    <T> T chatForObject(String systemPrompt, String userMessage, Class<T> clazz);

    /**
     * 带工具调用的对话 — LLM 可以自主决定调用哪些工具
     * <p>
     * Agent 循环的核心：LLM 思考 → 调用工具 → 获得结果 → 再思考
     * 本方法内部处理多轮工具调用，返回最终的文本响应。
     *
     * @param systemPrompt 系统提示词
     * @param userPrompt   用户提示词
     * @param tools        可用的工具列表
     * @param context      上下文（用于在工具调用之间传递数据）
     * @return 最终文本响应（所有工具调用完成后）
     */
    String chatWithTools(String systemPrompt, String userPrompt,
                         java.util.List<?> tools, java.util.Map<String, Object> context);

    /**
     * SSE 流式对话 — 逐 token 推送响应，用于实时展示
     * <p>
     * 适用于前端"打字机效果"的场景，用户能实时看到 LLM 的输出。
     *
     * @param systemPrompt 系统提示词
     * @param userMessage  用户消息
     * @return 字符流（每个元素是一个 token 片段）
     */
    reactor.core.publisher.Flux<String> chatStream(String systemPrompt, String userMessage);

    /**
     * 估算文本的 Token 数量（不调用 LLM，纯客户端计算）
     * <p>
     * 用于：预算控制、截断、成本预估。
     * 这是估算值（不同模型 tokenizer 不同），用于决策，不要求 100% 精确。
     *
     * @param text 待估算的文本
     * @return 估算的 token 数
     */
    int estimateTokens(String text);
}
