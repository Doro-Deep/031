package com.logsearch.model;

import lombok.Builder;
import lombok.Data;
import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * 搜索结果模型
 * 封装搜索返回的所有数据，包括日志列表、分页信息和聚合统计
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SearchResult {

    /**
     * 搜索结果列表
     */
    private List<LogEntry> logs;

    /**
     * 总命中数
     */
    private Long totalHits;

    /**
     * 当前页码
     */
    private Integer page;

    /**
     * 每页大小
     */
    private Integer pageSize;

    /**
     * 总页数
     */
    private Integer totalPages;

    /**
     * 查询耗时（毫秒）
     */
    private Long queryTimeMs;

    /**
     * 按日志级别聚合统计
     * key: 日志级别名称, value: 数量
     */
    private Map<String, Long> levelAggregation;

    /**
     * 按应用聚合统计
     * key: 应用名称, value: 数量
     */
    private Map<String, Long> applicationAggregation;

    /**
     * 按模块聚合统计
     * key: 模块名称, value: 数量
     */
    private Map<String, Long> moduleAggregation;

    /**
     * 按时间聚合统计（小时级）
     * key: 时间字符串, value: 数量
     */
    private Map<String, Long> timeAggregation;

    /**
     * 关键词高亮片段
     * key: 日志ID, value: 字段名到高亮内容的映射
     */
    private Map<String, Map<String, List<String>>> highlights;

    /**
     * 查询是否成功
     */
    private Boolean success;

    /**
     * 错误消息（如果查询失败）
     */
    private String errorMessage;

    /**
     * 检查是否还有下一页
     * @return 如果有下一页返回true
     */
    public boolean hasNextPage() {
        return page < totalPages - 1;
    }

    /**
     * 检查是否有上一页
     * @return 如果有上一页返回true
     */
    public boolean hasPreviousPage() {
        return page > 0;
    }

    /**
     * 获取当前页的记录数
     * @return 当前页的记录数
     */
    public int getCurrentPageSize() {
        return logs != null ? logs.size() : 0;
    }

    /**
     * 获取日志级别的统计信息描述
     * @return 统计描述
     */
    public String getLevelStats() {
        if (levelAggregation == null || levelAggregation.isEmpty()) {
            return "无级别统计";
        }
        StringBuilder sb = new StringBuilder();
        levelAggregation.forEach((level, count) -> 
            sb.append(level).append(": ").append(count).append(", "));
        if (sb.length() > 2) {
            sb.setLength(sb.length() - 2);
        }
        return sb.toString();
    }

    /**
     * 获取指定日志的高亮内容
     * @param logId 日志ID
     * @param fieldName 字段名
     * @return 高亮内容列表
     */
    public List<String> getHighlightsForLog(String logId, String fieldName) {
        if (highlights == null || logId == null || fieldName == null) {
            return null;
        }
        Map<String, List<String>> fieldHighlights = highlights.get(logId);
        return fieldHighlights != null ? fieldHighlights.get(fieldName) : null;
    }
}
