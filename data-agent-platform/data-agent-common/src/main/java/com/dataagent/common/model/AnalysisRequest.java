package com.dataagent.common.model;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Builder;

/**
 * 分析请求 — 用户通过 API 提交的分析问题
 * <p>
 * 使用 Jakarta Bean Validation 做参数校验，在 Controller 层自动拦截非法请求。
 * <p>
 * 注意：Lombok @Builder 在 Record 上不支持 @Builder.Default。
 * 默认值通过紧凑构造函数实现。
 */
@Builder
public record AnalysisRequest(

        /** 自然语言查询内容，如："上月各产品线的销售额和环比增长率" */
        @NotBlank(message = "查询内容不能为空")
        @Size(max = 2000, message = "查询内容不能超过 2000 个字符")
        String query,

        /** 用户标识（用于限流和偏好） */
        @Size(max = 36, message = "用户ID长度不能超过36")
        String userId,

        /** 会话ID：传已有ID则继续对话，不传则新建会话 */
        String sessionId,

        /** 最大返回数据行数，范围 1-1000，默认 100 */
        @Min(value = 1, message = "最小行数为1")
        @Max(value = 1000, message = "最大行数为1000")
        Integer maxRows,

        /** 是否使用 SSE 流式返回，默认 true */
        Boolean stream
) {
    // -- 紧凑构造函数：设置默认值（替代 @Builder.Default） --
    public AnalysisRequest {
        if (maxRows == null) maxRows = 100;
        if (stream == null) stream = true;
    }
}
