package com.dataagent.core.llm;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Spring AI 实现 — 基于 ChatClient 的 LLM 服务
 * <p>
 * 这是 LlmService 的 Spring AI 实现，底层可对接：
 * - OpenAI (GPT-4o / GPT-4o-mini)
 * - Anthropic (Claude 3.5 Sonnet)
 * <p>
 * 切换模型只需改 application.yml 中的 spring.ai.xxx 配置，
 * 不需要改任何业务代码。
 */
@Slf4j
@Service
public class SpringAiLlmService implements LlmService {

    /** Spring AI 提供的统一 Chat 客户端 */
    private final ChatClient chatClient;

    /** JSON 处理 */
    private final ObjectMapper objectMapper;

    public SpringAiLlmService(ChatClient.Builder builder, ObjectMapper objectMapper) {
        // ChatClient.Builder 由 Spring AI 自动配置
        this.chatClient = builder.build();
        this.objectMapper = objectMapper;
    }

    /**
     * 非流式对话 — 发送 System + User 消息，返回文本响应
     */
    @Override
    public String chat(String systemPrompt, String userMessage) {
        log.debug("LLM调用: systemPrompt={}chars, userMessage={}chars",
                systemPrompt != null ? systemPrompt.length() : 0,
                userMessage != null ? userMessage.length() : 0);

        try {
            // Spring AI ChatClient 要求 system prompt 不能为 null 或空字符串
            var prompt = chatClient.prompt()
                    .user(userMessage != null ? userMessage : "");
            if (systemPrompt != null && !systemPrompt.isBlank()) {
                prompt = prompt.system(systemPrompt);
            }
            String response = prompt.call().content();

            if (response == null) {
                log.warn("LLM返回空内容");
                return "";
            }
            log.debug("LLM响应: {} chars", response.length());
            return response;
        } catch (Exception e) {
            log.error("LLM调用失败", e);
            throw new RuntimeException("LLM调用失败: " + e.getMessage(), e);
        }
    }

    /**
     * 结构化输出 — LLM 返回 JSON，自动反序列化
     */
    @Override
    @SuppressWarnings("unchecked")
    public <T> T chatForObject(String systemPrompt, String userMessage, Class<T> clazz) {
        String raw = chat(systemPrompt, userMessage);

        // 处理数组类型
        if (clazz.isArray()) {
            try {
                Class<?> componentType = clazz.getComponentType();
                List<Object> list = objectMapper.readValue(raw,
                        objectMapper.getTypeFactory().constructCollectionType(List.class, componentType));
                return (T) list.toArray();
            } catch (JsonProcessingException e) {
                log.error("JSON数组解析失败: {}", e.getMessage());
                throw new RuntimeException("JSON解析失败: " + e.getMessage());
            }
        }

        // 处理普通对象
        try {
            return objectMapper.readValue(raw, clazz);
        } catch (JsonProcessingException e) {
            log.error("JSON对象解析失败: targetClass={}", clazz.getName());
            // 尝试从 LLM 输出中提取 JSON
            String extracted = extractJson(raw);
            try {
                return objectMapper.readValue(extracted, clazz);
            } catch (JsonProcessingException ex) {
                throw new RuntimeException("JSON解析失败: " + ex.getMessage());
            }
        }
    }

    /**
     * 带工具调用的对话（简化版）— 暂不支持复杂多轮工具调用
     * <p>
     * 完整实现需要：
     * 1. 定义 Function Calling 工具
     * 2. 处理 LLM 返回的 tool_calls
     * 3. 执行工具 → 传递结果 → LLM再次推理
     */
    @Override
    public String chatWithTools(String systemPrompt, String userPrompt,
                                 List<?> tools, Map<String, Object> context) {
        // 简化版：直接把工具描述注入 Prompt，让 LLM"模拟"工具调用
        StringBuilder toolDescriptions = new StringBuilder();
        if (tools != null && !tools.isEmpty()) {
            toolDescriptions.append("\n可用工具：\n");
            for (Object tool : tools) {
                toolDescriptions.append("  ").append(tool.toString()).append("\n");
            }
        }

        String fullPrompt = userPrompt + toolDescriptions;
        return chat(systemPrompt, fullPrompt);
    }

    /**
     * SSE 流式对话 — 逐 token 推送（暂用非流式模拟）
     */
    @Override
    public reactor.core.publisher.Flux<String> chatStream(String systemPrompt, String userMessage) {
        // 简化版：返回完整响应包装为 Flux
        String response = chat(systemPrompt, userMessage);
        return reactor.core.publisher.Flux.just(response);
    }

    /**
     * Token 数量估算 — 英文 ~4字符/token，中文 ~1.5字符/token
     * <p>
     * 这是估算值，用于预算控制和截断决策。
     */
    @Override
    public int estimateTokens(String text) {
        if (text == null || text.isEmpty()) return 0;

        int chineseChars = 0;
        int otherChars = 0;

        for (char c : text.toCharArray()) {
            if (Character.UnicodeBlock.of(c) == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS
                    || Character.UnicodeBlock.of(c) == Character.UnicodeBlock.CJK_SYMBOLS_AND_PUNCTUATION
                    || Character.UnicodeBlock.of(c) == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS) {
                chineseChars++;
            } else {
                otherChars++;
            }
        }

        // 中文约 1.5 字符/token，英文约 4 字符/token
        return (int) (chineseChars / 1.5 + otherChars / 4.0);
    }

    /**
     * 从 LLM 输出中提取 JSON 内容
     * <p>
     * LLM 输出可能包含 Markdown 代码块标记或额外解释文字，
     * 需要从中提取纯 JSON 部分。
     */
    private String extractJson(String llmOutput) {
        String trimmed = llmOutput.trim();

        // 提取 ```json ... ``` 代码块
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("```(?:json)?\\s*\\n?([\\s\\S]*?)```")
                .matcher(trimmed);
        if (m.find()) {
            return m.group(1).trim();
        }

        // 找第一个 { 到最后一个 }
        int start = trimmed.indexOf('{');
        int end = trimmed.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return trimmed.substring(start, end + 1);
        }

        // 找第一个 [ 到最后一个 ]
        start = trimmed.indexOf('[');
        end = trimmed.lastIndexOf(']');
        if (start >= 0 && end > start) {
            return trimmed.substring(start, end + 1);
        }

        return trimmed;
    }
}
