package com.logsearch.search;

import com.logsearch.index.LuceneIndexManager;
import com.logsearch.model.*;
import lombok.extern.slf4j.Slf4j;
import org.apache.lucene.document.Document;
import org.apache.lucene.index.IndexReader;
import org.apache.lucene.index.Term;
import org.apache.lucene.queryparser.classic.QueryParser;
import org.apache.lucene.search.*;
import org.apache.lucene.search.highlight.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.wltea.analyzer.lucene.IKAnalyzer;

import javax.annotation.PostConstruct;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 搜索服务
 * 执行多条件搜索查询，支持分页、高亮、聚合统计
 */
@Slf4j
@Service
public class SearchService {

    @Autowired
    private LuceneIndexManager luceneIndexManager;

    @Autowired
    private QueryBuilder queryBuilder;

    @Autowired
    private IKAnalyzer ikAnalyzer;

    /**
     * 最大返回结果数
     */
    @Value("${log.search.max-results:10000}")
    private int maxResults;

    /**
     * 默认分页大小
     */
    @Value("${log.search.default-page-size:20}")
    private int defaultPageSize;

    /**
     * 日期时间格式器
     */
    private static final DateTimeFormatter ISO_FORMATTER = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    /**
     * 执行搜索
     * @param request 搜索请求
     * @return 搜索结果
     */
    public SearchResult search(SearchRequest request) {
        long startTime = System.currentTimeMillis();

        if (request == null) {
            return SearchResult.builder()
                .success(false)
                .errorMessage("搜索请求为空")
                .build();
        }

        request.validate();

        try {
            Query query = queryBuilder.buildQuery(request);
            Sort sort = queryBuilder.buildSort(request);
            
            var shards = luceneIndexManager.getShards();
            
            if (shards.isEmpty()) {
                return SearchResult.builder()
                    .success(true)
                    .logs(new ArrayList<>())
                    .totalHits(0L)
                    .page(request.getPage())
                    .pageSize(request.getPageSize())
                    .totalPages(0)
                    .queryTimeMs(System.currentTimeMillis() - startTime)
                    .build();
            }

            List<ScoreDoc> allScoreDocs = new ArrayList<>();
            Map<String, List<LogEntry>> shardResults = new ConcurrentHashMap<>();
            Map<String, TopDocs> shardTopDocs = new ConcurrentHashMap<>();

            for (var entry : shards.entrySet()) {
                IndexSearcher searcher = entry.getValue().getSearcher();
                int searchLimit = Math.min(maxResults, request.getOffset() + request.getPageSize() + 100);
                
                TopDocs topDocs;
                if (sort == Sort.RELEVANCE) {
                    topDocs = searcher.search(query, searchLimit);
                } else {
                    topDocs = searcher.search(query, searchLimit, sort, true);
                }
                
                shardTopDocs.put(entry.getKey(), topDocs);
                
                for (ScoreDoc scoreDoc : topDocs.scoreDocs) {
                    allScoreDocs.add(scoreDoc);
                }
            }

            allScoreDocs.sort((a, b) -> {
                if (sort == Sort.RELEVANCE) {
                    return Float.compare(b.score, a.score);
                } else {
                    if (a instanceof FieldDoc && b instanceof FieldDoc) {
                        FieldDoc fa = (FieldDoc) a;
                        FieldDoc fb = (FieldDoc) b;
                        for (int i = 0; i < fa.fields.length; i++) {
                            int cmp = compareFields(fa.fields[i], fb.fields[i], Boolean.TRUE.equals(request.getSortDesc()));
                            if (cmp != 0) {
                                return cmp;
                            }
                        }
                    }
                    return Float.compare(b.score, a.score);
                }
            });

            int from = request.getOffset();
            int to = Math.min(from + request.getPageSize(), allScoreDocs.size());
            
            List<LogEntry> results = new ArrayList<>();
            Map<String, Map<String, List<String>>> highlights = new HashMap<>();
            
            Highlighter highlighter = null;
            if (Boolean.TRUE.equals(request.getHighlight())) {
                highlighter = createHighlighter(query, request);
            }

            for (int i = from; i < to; i++) {
                ScoreDoc scoreDoc = allScoreDocs.get(i);
                
                for (var entry : shards.entrySet()) {
                    IndexSearcher searcher = entry.getValue().getSearcher();
                    try {
                        Document doc = searcher.doc(scoreDoc.doc);
                        LogEntry logEntry = convertToLogEntry(doc);
                        results.add(logEntry);
                        
                        if (highlighter != null) {
                            Map<String, List<String>> highlightMap = getHighlights(highlighter, doc, query);
                            if (!highlightMap.isEmpty()) {
                                highlights.put(logEntry.getId(), highlightMap);
                            }
                        }
                        break;
                    } catch (Exception e) {
                    }
                }
            }

            long totalHits = allScoreDocs.size();
            int totalPages = (int) Math.ceil((double) totalHits / request.getPageSize());

            Map<String, Long> levelAggregation = aggregateByField(results, LuceneIndexManager.FieldNames.LEVEL);
            Map<String, Long> appAggregation = aggregateByField(results, LuceneIndexManager.FieldNames.APPLICATION);
            Map<String, Long> moduleAggregation = aggregateByField(results, LuceneIndexManager.FieldNames.MODULE);

            return SearchResult.builder()
                .success(true)
                .logs(results)
                .totalHits(totalHits)
                .page(request.getPage())
                .pageSize(request.getPageSize())
                .totalPages(totalPages)
                .queryTimeMs(System.currentTimeMillis() - startTime)
                .levelAggregation(levelAggregation)
                .applicationAggregation(appAggregation)
                .moduleAggregation(moduleAggregation)
                .highlights(highlights.isEmpty() ? null : highlights)
                .build();

        } catch (Exception e) {
            log.error("执行搜索失败", e);
            return SearchResult.builder()
                .success(false)
                .errorMessage("搜索失败: " + e.getMessage())
                .queryTimeMs(System.currentTimeMillis() - startTime)
                .build();
        }
    }

    /**
     * 按指定字段聚合
     */
    private Map<String, Long> aggregateByField(List<LogEntry> logs, String fieldName) {
        Map<String, Long> aggregation = new LinkedHashMap<>();
        
        for (LogEntry log : logs) {
            String value = null;
            switch (fieldName) {
                case LuceneIndexManager.FieldNames.LEVEL:
                    value = log.getLevel() != null ? log.getLevel().getName() : null;
                    break;
                case LuceneIndexManager.FieldNames.APPLICATION:
                    value = log.getApplication();
                    break;
                case LuceneIndexManager.FieldNames.MODULE:
                    value = log.getModule();
                    break;
            }
            
            if (value != null) {
                aggregation.merge(value, 1L, Long::sum);
            }
        }
        
        return aggregation;
    }

    /**
     * 根据ID查找日志
     * @param id 日志ID
     * @return 日志条目
     */
    public LogEntry findById(String id) {
        if (id == null || id.isEmpty()) {
            return null;
        }

        TermQuery query = new TermQuery(new Term(LuceneIndexManager.FieldNames.ID, id));
        var shards = luceneIndexManager.getShards();

        for (var entry : shards.entrySet()) {
            try {
                IndexSearcher searcher = entry.getValue().getSearcher();
                TopDocs topDocs = searcher.search(query, 1);
                
                if (topDocs.totalHits.value > 0) {
                    Document doc = searcher.doc(topDocs.scoreDocs[0].doc);
                    return convertToLogEntry(doc);
                }
            } catch (IOException e) {
                log.error("查找日志失败: {}", id, e);
            }
        }

        return null;
    }

    /**
     * 根据追踪ID查找相关日志
     * @param traceId 追踪ID
     * @param limit 最大返回数
     * @return 日志列表
     */
    public List<LogEntry> findByTraceId(String traceId, int limit) {
        if (traceId == null || traceId.isEmpty()) {
            return new ArrayList<>();
        }

        SearchRequest request = SearchRequest.builder()
            .traceId(traceId)
            .pageSize(limit)
            .sortField("timestamp")
            .sortDesc(false)
            .build();

        SearchResult result = search(request);
        return result.getLogs() != null ? result.getLogs() : new ArrayList<>();
    }

    /**
     * 获取统计信息
     * @param startTime 开始时间
     * @param endTime 结束时间
     * @return 统计结果
     */
    public Map<String, Object> getStatistics(LocalDateTime startTime, LocalDateTime endTime) {
        Map<String, Object> stats = new LinkedHashMap<>();
        
        SearchRequest request = SearchRequest.builder()
            .startTime(startTime)
            .endTime(endTime)
            .pageSize(0)
            .build();
        
        SearchResult result = search(request);
        
        stats.put("totalLogs", result.getTotalHits());
        stats.put("levelBreakdown", result.getLevelAggregation());
        stats.put("applicationBreakdown", result.getApplicationAggregation());
        
        if (startTime != null) {
            stats.put("timeRangeStart", startTime.toString());
        }
        if (endTime != null) {
            stats.put("timeRangeEnd", endTime.toString());
        }
        
        return stats;
    }

    /**
     * 创建高亮器
     */
    private Highlighter createHighlighter(Query query, SearchRequest request) {
        try {
            QueryScorer scorer = new QueryScorer(query);
            org.apache.lucene.search.highlight.Formatter formatter = new SimpleHTMLFormatter(
                request.getHighlightPreTag() != null ? request.getHighlightPreTag() : "<em>",
                request.getHighlightPostTag() != null ? request.getHighlightPostTag() : "</em>"
            );
            
            Highlighter highlighter = new Highlighter(formatter, scorer);
            highlighter.setTextFragmenter(new SimpleSpanFragmenter(scorer, 100));
            
            return highlighter;
        } catch (Exception e) {
            log.error("创建高亮器失败", e);
            return null;
        }
    }

    /**
     * 获取高亮片段
     */
    private Map<String, List<String>> getHighlights(Highlighter highlighter, Document doc, Query query) {
        Map<String, List<String>> highlights = new HashMap<>();
        
        String[] highlightFields = {
            LuceneIndexManager.FieldNames.MESSAGE,
            LuceneIndexManager.FieldNames.EXCEPTION_STACK,
            LuceneIndexManager.FieldNames.EXCEPTION_MESSAGE
        };
        
        for (String field : highlightFields) {
            String text = doc.get(field);
            if (text != null && !text.isEmpty()) {
                try {
                    String[] fragments = highlighter.getBestFragments(ikAnalyzer, field, text, 3);
                    if (fragments != null && fragments.length > 0) {
                        highlights.put(field, Arrays.asList(fragments));
                    }
                } catch (Exception e) {
                }
            }
        }
        
        return highlights;
    }

    /**
     * 比较排序字段
     */
    private int compareFields(Object a, Object b, boolean descending) {
        if (a == null && b == null) return 0;
        if (a == null) return descending ? 1 : -1;
        if (b == null) return descending ? -1 : 1;
        
        int cmp;
        if (a instanceof Comparable && b instanceof Comparable) {
            cmp = ((Comparable) a).compareTo(b);
        } else {
            cmp = a.toString().compareTo(b.toString());
        }
        
        return descending ? -cmp : cmp;
    }

    /**
     * 将Lucene Document转换为LogEntry
     */
    private LogEntry convertToLogEntry(Document doc) {
        LogEntry.LogEntryBuilder builder = LogEntry.builder();
        
        builder.id(doc.get(LuceneIndexManager.FieldNames.ID));
        
        String timestampStr = doc.get(LuceneIndexManager.FieldNames.TIMESTAMP);
        if (timestampStr != null) {
            try {
                builder.timestamp(LocalDateTime.parse(timestampStr, ISO_FORMATTER));
            } catch (Exception e) {
            }
        }
        
        String levelStr = doc.get(LuceneIndexManager.FieldNames.LEVEL);
        if (levelStr != null) {
            builder.level(LogLevel.fromString(levelStr));
        }
        
        builder.application(doc.get(LuceneIndexManager.FieldNames.APPLICATION));
        builder.module(doc.get(LuceneIndexManager.FieldNames.MODULE));
        builder.threadName(doc.get(LuceneIndexManager.FieldNames.THREAD_NAME));
        builder.className(doc.get(LuceneIndexManager.FieldNames.CLASS_NAME));
        builder.methodName(doc.get(LuceneIndexManager.FieldNames.METHOD_NAME));
        
        String lineNumberStr = doc.get(LuceneIndexManager.FieldNames.LINE_NUMBER);
        if (lineNumberStr != null) {
            try {
                builder.lineNumber(Integer.parseInt(lineNumberStr));
            } catch (NumberFormatException e) {
            }
        }
        
        builder.message(doc.get(LuceneIndexManager.FieldNames.MESSAGE));
        builder.exceptionStack(doc.get(LuceneIndexManager.FieldNames.EXCEPTION_STACK));
        builder.exceptionType(doc.get(LuceneIndexManager.FieldNames.EXCEPTION_TYPE));
        builder.exceptionMessage(doc.get(LuceneIndexManager.FieldNames.EXCEPTION_MESSAGE));
        builder.sourceHost(doc.get(LuceneIndexManager.FieldNames.SOURCE_HOST));
        builder.processId(doc.get(LuceneIndexManager.FieldNames.PROCESS_ID));
        builder.traceId(doc.get(LuceneIndexManager.FieldNames.TRACE_ID));
        builder.spanId(doc.get(LuceneIndexManager.FieldNames.SPAN_ID));
        
        String indexedStr = doc.get(LuceneIndexManager.FieldNames.INDEXED_AT);
        if (indexedStr != null) {
            try {
                builder.indexedAt(LocalDateTime.parse(indexedStr, ISO_FORMATTER));
            } catch (Exception e) {
            }
        }
        
        return builder.build();
    }
}
