package com.logsearch.model;

import lombok.Builder;
import lombok.Data;
import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;

/**
 * API统一响应模型
 * 用于封装所有HTTP接口的返回结果
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ApiResponse<T> {

    /**
     * 请求是否成功
     */
    private Boolean success;

    /**
     * 状态码
     * 200: 成功
     * 400: 参数错误
     * 401: 未授权
     * 403: 禁止访问
     * 404: 资源不存在
     * 500: 服务器内部错误
     */
    private Integer code;

    /**
     * 提示消息
     */
    private String message;

    /**
     * 响应数据
     */
    private T data;

    /**
     * 时间戳
     */
    @Builder.Default
    private Long timestamp = System.currentTimeMillis();

    /**
     * 请求ID，用于追踪请求
     */
    private String requestId;

    /**
     * 创建成功响应
     * @param data 数据
     * @param message 消息
     * @return 成功响应
     */
    public static <T> ApiResponse<T> success(T data, String message) {
        return ApiResponse.<T>builder()
            .success(true)
            .code(200)
            .message(message != null ? message : "操作成功")
            .data(data)
            .timestamp(System.currentTimeMillis())
            .build();
    }

    /**
     * 创建成功响应（不带数据）
     * @param message 消息
     * @return 成功响应
     */
    public static <T> ApiResponse<T> success(String message) {
        return success(null, message);
    }

    /**
     * 创建成功响应（只有数据）
     * @param data 数据
     * @return 成功响应
     */
    public static <T> ApiResponse<T> success(T data) {
        return success(data, "操作成功");
    }

    /**
     * 创建错误响应
     * @param code 错误码
     * @param message 错误消息
     * @return 错误响应
     */
    public static <T> ApiResponse<T> error(Integer code, String message) {
        return ApiResponse.<T>builder()
            .success(false)
            .code(code)
            .message(message)
            .timestamp(System.currentTimeMillis())
            .build();
    }

    /**
     * 创建错误响应（默认500）
     * @param message 错误消息
     * @return 错误响应
     */
    public static <T> ApiResponse<T> error(String message) {
        return error(500, message);
    }

    /**
     * 创建未授权响应
     * @param message 错误消息
     * @return 未授权响应
     */
    public static <T> ApiResponse<T> unauthorized(String message) {
        return error(401, message != null ? message : "未授权访问");
    }

    /**
     * 创建禁止访问响应
     * @param message 错误消息
     * @return 禁止访问响应
     */
    public static <T> ApiResponse<T> forbidden(String message) {
        return error(403, message != null ? message : "无权限访问");
    }

    /**
     * 创建参数错误响应
     * @param message 错误消息
     * @return 参数错误响应
     */
    public static <T> ApiResponse<T> badRequest(String message) {
        return error(400, message != null ? message : "参数错误");
    }

    /**
     * 创建资源不存在响应
     * @param message 错误消息
     * @return 资源不存在响应
     */
    public static <T> ApiResponse<T> notFound(String message) {
        return error(404, message != null ? message : "资源不存在");
    }
}
