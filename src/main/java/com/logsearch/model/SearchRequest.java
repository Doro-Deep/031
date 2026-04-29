package com.logsearch.model;

import lombok.Builder;
import lombok.Data;
import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 搜索请求模型
 * 封装多条件搜索的所有参数
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SearchRequest {

    /**
     * 关键词搜索内容
     * 支持空格分隔的多词搜索
     */
    private String keyword;

    /**
     * 指定搜索的字段
     * 如果为空则搜索所有文本字段
     */
    private List<String> searchFields;

    /**
     * 日志级别过滤
     * 支持同时过滤多个级别
     */
    private List<LogLevel> levels;

    /**
     * 应用名称过滤
     */
    private List<String> applications;

    /**
     * 模块名称过滤
     */
    private List<String> modules;

    /**
     * 类名过滤（支持通配符）
     */
    private String classNamePattern;

    /**
     * 方法名过滤（支持通配符）
     */
    private String methodNamePattern;

    /**
     * 线程名过滤（支持通配符）
     */
    private String threadNamePattern;

    /**
     * 源主机过滤
     */
    private List<String> sourceHosts;

    /**
     * 追踪ID过滤
     */
    private String traceId;

    /**
     * 跨度ID过滤
     */
    private String spanId;

    /**
     * 开始时间
     */
    private LocalDateTime startTime;

    /**
     * 结束时间
     */
    private LocalDateTime endTime;

    /**
     * 是否仅搜索异常日志
     */
    @Builder.Default
    private Boolean exceptionOnly = false;

    /**
     * 异常类型过滤
     */
    private String exceptionType;

    /**
     * 扩展属性过滤
     * 键值对形式，如 {"userId": "123", "env": "prod"}
     */
    private Map<String, String> properties;

    /**
     * 分页：页码，从0开始
     */
    @Builder.Default
    private Integer page = 0;

    /**
     * 分页：每页大小
     */
    @Builder.Default
    private Integer pageSize = 20;

    /**
     * 排序字段
     * 默认为timestamp
     */
    @Builder.Default
    private String sortField = "timestamp";

    /**
     * 排序方向
     * true为降序，false为升序
     */
    @Builder.Default
    private Boolean sortDesc = true;

    /**
     * 是否启用高亮
     */
    @Builder.Default
    private Boolean highlight = true;

    /**
     * 高亮前置标签
     */
    @Builder.Default
    private String highlightPreTag = "<em>";

    /**
     * 高亮后置标签
     */
    @Builder.Default
    private String highlightPostTag = "</em>";

    /**
     * 最大高亮片段数
     */
    @Builder.Default
    private Integer maxHighlights = 3;

    /**
     * 模糊搜索的编辑距离
     * 0-2，0表示精确匹配
     */
    @Builder.Default
    private Integer fuzzyDistance = 0;

    /**
     * 是否启用短语搜索
     * 启用时关键词作为完整短语进行匹配
     */
    @Builder.Default
    private Boolean phraseSearch = false;

    /**
     * 验证搜索请求参数
     * @return 如果参数有效返回true
     */
    public boolean validate() {
        if (page < 0) {
            page = 0;
        }
        if (pageSize <= 0) {
            pageSize = 20;
        }
        if (pageSize > 1000) {
            pageSize = 1000;
        }
        if (fuzzyDistance < 0) {
            fuzzyDistance = 0;
        }
        if (fuzzyDistance > 2) {
            fuzzyDistance = 2;
        }
        return true;
    }

    /**
     * 计算跳过的记录数
     * @return 跳过的记录数
     */
    public int getOffset() {
        return page * pageSize;
    }

    /**
     * 判断是否有时间范围限制
     * @return 如果有时间范围限制返回true
     */
    public boolean hasTimeRange() {
        return startTime != null || endTime != null;
    }

    /**
     * 判断是否有级别过滤
     * @return 如果有级别过滤返回true
     */
    public boolean hasLevelFilter() {
        return levels != null && !levels.isEmpty();
    }

    /**
     * 判断是否有应用过滤
     * @return 如果有应用过滤返回true
     */
    public boolean hasApplicationFilter() {
        return applications != null && !applications.isEmpty();
    }
}
