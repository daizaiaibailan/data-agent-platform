package com.dataagent.common.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * SQL 安全检查结果
 * <p>
 * 由 SqlSecurityChecker 产出，包含是否通过以及具体的违规项列表。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SecurityCheckResult {

    /** 是否通过安全检查 */
    private boolean isSafe;

    /** 违规项列表（每个元素是具体的违规描述） */
    private List<String> violations;

    /**
     * 创建"通过"的结果
     */
    public static SecurityCheckResult safe() {
        return SecurityCheckResult.builder()
                .isSafe(true)
                .violations(List.of())
                .build();
    }

    /**
     * 创建"不通过"的结果
     */
    public static SecurityCheckResult unsafe(List<String> violations) {
        return SecurityCheckResult.builder()
                .isSafe(false)
                .violations(violations)
                .build();
    }
}
