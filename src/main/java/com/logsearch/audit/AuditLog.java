package com.logsearch.audit;

import lombok.Builder;
import lombok.Data;
import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 审计日志实体
 * 记录系统关键操作，用于追溯和审计
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuditLog {

    /**
     * 日志唯一ID
     */
    private String id;

    /**
     * 操作时间
     */
    private LocalDateTime timestamp;

    /**
     * 操作类型
     */
    private AuditAction action;

    /**
     * 操作模块
     */
    private AuditModule module;

    /**
     * 操作人用户名
     */
    private String username;

    /**
     * 操作人ID
     */
    private String userId;

    /**
     * 操作人角色
     */
    private String userRole;

    /**
     * 操作描述
     */
    private String description;

    /**
     * 操作详情（JSON格式）
     */
    private String details;

    /**
     * 客户端IP
     */
    private String clientIp;

    /**
     * 请求URI
     */
    private String requestUri;

    /**
     * 请求方法
     */
    private String requestMethod;

    /**
     * 操作是否成功
     */
    private Boolean success;

    /**
     * 错误消息（如果失败）
     */
    private String errorMessage;

    /**
     * 耗时（毫秒）
     */
    private Long durationMs;
}
