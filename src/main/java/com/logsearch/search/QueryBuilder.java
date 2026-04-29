package com.logsearch.search;

import com.logsearch.index.LuceneIndexManager;
import com.logsearch.model.LogLevel;
import com.logsearch.model.SearchRequest;
import lombok.extern.slf4j.Slf4j;
import org.apache.lucene.document.IntPoint;
import org.apache.lucene.document.LongPoint;
import org.apache.lucene.index.Term;
import org.apache.lucene.queryparser.classic.MultiFieldQueryParser;
import org.apache.lucene.queryparser.classic.ParseException;
import org.apache.lucene.queryparser.classic.QueryParser;
import org.apache.lucene.search.*;
import org.apache.lucene.util.BytesRef;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.wltea.analyzer.lucene.IKAnalyzer;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 搜索查询构建器
 * 将SearchRequest转换为Lucene查询
 * 支持多条件组合查询、模糊查询、短语查询等
 */
@Slf4j
@Component
public class QueryBuilder {

    @Autowired
    private IKAnalyzer ikAnalyzer;

    /**
     * 默认搜索字段
     */
    private static final String[] DEFAULT_SEARCH_FIELDS = {
        LuceneIndexManager.FieldNames.MESSAGE,
        LuceneIndexManager.FieldNames.EXCEPTION_STACK,
        LuceneIndexManager.FieldNames.EXCEPTION_MESSAGE,
        LuceneIndexManager.FieldNames.CLASS_NAME,
        LuceneIndexManager.FieldNames.METHOD_NAME
    };

    /**
     * 日期时间格式器
     */
    private static final DateTimeFormatter ISO_FORMATTER = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    /**
     * 构建Lucene查询
     * @param request 搜索请求
     * @return Lucene查询对象
     */
    public Query buildQuery(SearchRequest request) {
        if (request == null) {
            return new MatchAllDocsQuery();
        }

        BooleanQuery.Builder mainQuery = new BooleanQuery.Builder();
        boolean hasConditions = false;

        if (request.getKeyword() != null && !request.getKeyword().trim().isEmpty()) {
            Query keywordQuery = buildKeywordQuery(request);
            if (keywordQuery != null) {
                mainQuery.add(keywordQuery, BooleanClause.Occur.MUST);
                hasConditions = true;
            }
        }

        if (request.hasLevelFilter()) {
            Query levelQuery = buildLevelQuery(request.getLevels());
            mainQuery.add(levelQuery, BooleanClause.Occur.MUST);
            hasConditions = true;
        }

        if (request.hasApplicationFilter()) {
            Query appQuery = buildTermQuery(LuceneIndexManager.FieldNames.APPLICATION, request.getApplications());
            mainQuery.add(appQuery, BooleanClause.Occur.MUST);
            hasConditions = true;
        }

        if (request.getModules() != null && !request.getModules().isEmpty()) {
            Query moduleQuery = buildTermQuery(LuceneIndexManager.FieldNames.MODULE, request.getModules());
            mainQuery.add(moduleQuery, BooleanClause.Occur.MUST);
            hasConditions = true;
        }

        if (request.getClassNamePattern() != null && !request.getClassNamePattern().isEmpty()) {
            Query classQuery = buildWildcardQuery(LuceneIndexManager.FieldNames.CLASS_NAME, request.getClassNamePattern());
            mainQuery.add(classQuery, BooleanClause.Occur.MUST);
            hasConditions = true;
        }

        if (request.getMethodNamePattern() != null && !request.getMethodNamePattern().isEmpty()) {
            Query methodQuery = buildWildcardQuery(LuceneIndexManager.FieldNames.METHOD_NAME, request.getMethodNamePattern());
            mainQuery.add(methodQuery, BooleanClause.Occur.MUST);
            hasConditions = true;
        }

        if (request.getThreadNamePattern() != null && !request.getThreadNamePattern().isEmpty()) {
            Query threadQuery = buildWildcardQuery(LuceneIndexManager.FieldNames.THREAD_NAME, request.getThreadNamePattern());
            mainQuery.add(threadQuery, BooleanClause.Occur.MUST);
            hasConditions = true;
        }

        if (request.getSourceHosts() != null && !request.getSourceHosts().isEmpty()) {
            Query hostQuery = buildTermQuery(LuceneIndexManager.FieldNames.SOURCE_HOST, request.getSourceHosts());
            mainQuery.add(hostQuery, BooleanClause.Occur.MUST);
            hasConditions = true;
        }

        if (request.getTraceId() != null && !request.getTraceId().isEmpty()) {
            Query traceQuery = buildTermQuery(LuceneIndexManager.FieldNames.TRACE_ID, request.getTraceId());
            mainQuery.add(traceQuery, BooleanClause.Occur.MUST);
            hasConditions = true;
        }

        if (request.getSpanId() != null && !request.getSpanId().isEmpty()) {
            Query spanQuery = buildTermQuery(LuceneIndexManager.FieldNames.SPAN_ID, request.getSpanId());
            mainQuery.add(spanQuery, BooleanClause.Occur.MUST);
            hasConditions = true;
        }

        if (request.hasTimeRange()) {
            Query timeQuery = buildTimeRangeQuery(request.getStartTime(), request.getEndTime());
            mainQuery.add(timeQuery, BooleanClause.Occur.MUST);
            hasConditions = true;
        }

        if (Boolean.TRUE.equals(request.getExceptionOnly())) {
            Query exceptionQuery = buildTermQuery(LuceneIndexManager.FieldNames.IS_EXCEPTION, "true");
            mainQuery.add(exceptionQuery, BooleanClause.Occur.MUST);
            hasConditions = true;
        }

        if (request.getExceptionType() != null && !request.getExceptionType().isEmpty()) {
            Query exceptionTypeQuery = buildTermQuery(LuceneIndexManager.FieldNames.EXCEPTION_TYPE, request.getExceptionType());
            mainQuery.add(exceptionTypeQuery, BooleanClause.Occur.MUST);
            hasConditions = true;
        }

        if (request.getProperties() != null && !request.getProperties().isEmpty()) {
            Query propQuery = buildPropertiesQuery(request.getProperties());
            mainQuery.add(propQuery, BooleanClause.Occur.MUST);
            hasConditions = true;
        }

        if (!hasConditions) {
            return new MatchAllDocsQuery();
        }

        return mainQuery.build();
    }

    /**
     * 构建关键词查询
     */
    private Query buildKeywordQuery(SearchRequest request) {
        String keyword = request.getKeyword().trim();
        if (keyword.isEmpty()) {
            return null;
        }

        String[] searchFields = request.getSearchFields() != null && !request.getSearchFields().isEmpty()
            ? request.getSearchFields().toArray(new String[0])
            : DEFAULT_SEARCH_FIELDS;

        try {
            if (Boolean.TRUE.equals(request.getPhraseSearch())) {
                return buildPhraseQuery(searchFields, keyword);
            } else if (request.getFuzzyDistance() != null && request.getFuzzyDistance() > 0) {
                return buildFuzzyQuery(searchFields, keyword, request.getFuzzyDistance());
            } else {
                MultiFieldQueryParser parser = new MultiFieldQueryParser(searchFields, ikAnalyzer);
                parser.setDefaultOperator(QueryParser.Operator.OR);
                parser.setAllowLeadingWildcard(true);
                return parser.parse(keyword);
            }
        } catch (ParseException e) {
            log.error("解析关键词查询失败: {}", keyword, e);
            return new MatchAllDocsQuery();
        }
    }

    /**
     * 构建短语查询
     */
    private Query buildPhraseQuery(String[] fields, String phrase) {
        BooleanQuery.Builder query = new BooleanQuery.Builder();
        
        for (String field : fields) {
            PhraseQuery.Builder phraseQuery = new PhraseQuery.Builder();
            String[] terms = phrase.split("\\s+");
            for (int i = 0; i < terms.length; i++) {
                if (!terms[i].isEmpty()) {
                    phraseQuery.add(new Term(field, terms[i].toLowerCase()), i);
                }
            }
            phraseQuery.setSlop(0);
            query.add(phraseQuery.build(), BooleanClause.Occur.SHOULD);
        }
        
        return query.build();
    }

    /**
     * 构建模糊查询
     */
    private Query buildFuzzyQuery(String[] fields, String keyword, int distance) {
        BooleanQuery.Builder query = new BooleanQuery.Builder();
        
        for (String field : fields) {
            FuzzyQuery fuzzyQuery = new FuzzyQuery(new Term(field, keyword), distance);
            query.add(fuzzyQuery, BooleanClause.Occur.SHOULD);
        }
        
        return query.build();
    }

    /**
     * 构建日志级别查询
     */
    private Query buildLevelQuery(List<LogLevel> levels) {
        if (levels == null || levels.isEmpty()) {
            return new MatchAllDocsQuery();
        }

        BooleanQuery.Builder query = new BooleanQuery.Builder();
        for (LogLevel level : levels) {
            TermQuery termQuery = new TermQuery(
                new Term(LuceneIndexManager.FieldNames.LEVEL, level.getName())
            );
            query.add(termQuery, BooleanClause.Occur.SHOULD);
        }
        
        return query.build();
    }

    /**
     * 构建Term查询（多个值OR）
     */
    private Query buildTermQuery(String field, List<String> values) {
        if (values == null || values.isEmpty()) {
            return new MatchAllDocsQuery();
        }

        BooleanQuery.Builder query = new BooleanQuery.Builder();
        for (String value : values) {
            if (value != null && !value.isEmpty()) {
                TermQuery termQuery = new TermQuery(new Term(field, value));
                query.add(termQuery, BooleanClause.Occur.SHOULD);
            }
        }
        
        return query.build();
    }

    /**
     * 构建Term查询（单个值）
     */
    private Query buildTermQuery(String field, String value) {
        if (value == null || value.isEmpty()) {
            return new MatchAllDocsQuery();
        }
        return new TermQuery(new Term(field, value));
    }

    /**
     * 构建通配符查询
     */
    private Query buildWildcardQuery(String field, String pattern) {
        if (pattern == null || pattern.isEmpty()) {
            return new MatchAllDocsQuery();
        }

        String wildcardPattern = pattern;
        if (!pattern.contains("*") && !pattern.contains("?")) {
            wildcardPattern = "*" + pattern + "*";
        }
        
        return new WildcardQuery(new Term(field, wildcardPattern.toLowerCase()));
    }

    /**
     * 构建时间范围查询
     */
    private Query buildTimeRangeQuery(LocalDateTime startTime, LocalDateTime endTime) {
        if (startTime == null && endTime == null) {
            return new MatchAllDocsQuery();
        }

        long start = startTime != null 
            ? startTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            : Long.MIN_VALUE;
        
        long end = endTime != null
            ? endTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            : Long.MAX_VALUE;

        return LongPoint.newRangeQuery(
            LuceneIndexManager.FieldNames.TIMESTAMP_SORT, 
            start, 
            end
        );
    }

    /**
     * 构建扩展属性查询
     */
    private Query buildPropertiesQuery(Map<String, String> properties) {
        BooleanQuery.Builder query = new BooleanQuery.Builder();
        
        for (Map.Entry<String, String> entry : properties.entrySet()) {
            String field = "prop_" + entry.getKey();
            String value = entry.getValue();
            
            if (value != null && !value.isEmpty()) {
                Query propQuery;
                if (value.contains("*") || value.contains("?")) {
                    propQuery = new WildcardQuery(new Term(field, value));
                } else {
                    propQuery = new TermQuery(new Term(field, value));
                }
                query.add(propQuery, BooleanClause.Occur.MUST);
            }
        }
        
        return query.build();
    }

    /**
     * 构建排序对象
     */
    public Sort buildSort(SearchRequest request) {
        if (request == null) {
            return Sort.RELEVANCE;
        }

        String sortField = request.getSortField() != null ? request.getSortField() : "timestamp";
        boolean descending = Boolean.TRUE.equals(request.getSortDesc());

        SortField.Type sortType = SortField.Type.STRING;
        String actualSortField = sortField;

        switch (sortField.toLowerCase()) {
            case "timestamp":
            case "time":
                actualSortField = LuceneIndexManager.FieldNames.TIMESTAMP_SORT;
                sortType = SortField.Type.LONG;
                break;
            case "level":
                actualSortField = LuceneIndexManager.FieldNames.LEVEL;
                sortType = SortField.Type.STRING;
                break;
            case "application":
                actualSortField = LuceneIndexManager.FieldNames.APPLICATION;
                sortType = SortField.Type.STRING;
                break;
            case "score":
            case "relevance":
                return Sort.RELEVANCE;
            case "doc":
            case "indexorder":
                return Sort.INDEXORDER;
            default:
                sortType = SortField.Type.STRING;
        }

        SortField sortFieldObj = new SortField(actualSortField, sortType, descending);
        return new Sort(sortFieldObj);
    }

    /**
     * 获取默认搜索字段
     */
    public String[] getDefaultSearchFields() {
        return DEFAULT_SEARCH_FIELDS.clone();
    }
}
