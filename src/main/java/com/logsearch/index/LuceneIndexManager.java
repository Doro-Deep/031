package com.logsearch.index;

import com.logsearch.model.LogEntry;
import com.logsearch.model.LogLevel;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.document.*;
import org.apache.lucene.index.*;
import org.apache.lucene.search.*;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;
import org.apache.lucene.util.BytesRef;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;
import javax.annotation.PreDestroy;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Lucene索引管理器
 * 负责索引的创建、更新、删除和管理
 * 支持按时间分片创建多个索引目录，提高查询性能和管理效率
 */
@Slf4j
@Component
public class LuceneIndexManager {

    @Autowired
    private ChineseAnalyzer chineseAnalyzer;

    /**
     * 索引根目录路径
     */
    @Value("${log.index.directory:./data/index}")
    private String indexDirectory;

    /**
     * 索引分片策略
     * daily: 按天分片
     * hourly: 按小时分片
     * monthly: 按月分片
     */
    @Value("${log.index.shard-strategy:daily}")
    private String shardStrategy;

    /**
     * 提交间隔（毫秒）
     */
    @Value("${log.index.commit-interval-ms:5000}")
    private long commitIntervalMs;

    /**
     * 缓冲区大小（MB）
     */
    @Value("${log.index.buffer-size-mb:128}")
    private int bufferSizeMB;

    /**
     * 索引分片缓存
     * key: 分片目录路径, value: 分片信息
     */
    private final ConcurrentHashMap<String, IndexShard> shards = new ConcurrentHashMap<>();

    /**
     * 读写锁，用于索引操作的线程安全
     */
    private final ReadWriteLock indexLock = new ReentrantReadWriteLock();

    /**
     * 日期时间格式器
     */
    private final DateTimeFormatter dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private final DateTimeFormatter hourFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd-HH");
    private final DateTimeFormatter monthFormatter = DateTimeFormatter.ofPattern("yyyy-MM");

    /**
     * 索引文档的字段定义
     */
    public static final class FieldNames {
        public static final String ID = "id";
        public static final String TIMESTAMP = "timestamp";
        public static final String TIMESTAMP_SORT = "timestamp_sort";
        public static final String LEVEL = "level";
        public static final String APPLICATION = "application";
        public static final String MODULE = "module";
        public static final String THREAD_NAME = "threadName";
        public static final String CLASS_NAME = "className";
        public static final String METHOD_NAME = "methodName";
        public static final String LINE_NUMBER = "lineNumber";
        public static final String MESSAGE = "message";
        public static final String EXCEPTION_STACK = "exceptionStack";
        public static final String EXCEPTION_TYPE = "exceptionType";
        public static final String EXCEPTION_MESSAGE = "exceptionMessage";
        public static final String SOURCE_HOST = "sourceHost";
        public static final String PROCESS_ID = "processId";
        public static final String TRACE_ID = "traceId";
        public static final String SPAN_ID = "spanId";
        public static final String INDEXED_AT = "indexedAt";
        public static final String IS_EXCEPTION = "isException";
    }

    @PostConstruct
    public void init() throws IOException {
        log.info("初始化Lucene索引管理器，根目录: {}, 分片策略: {}", indexDirectory, shardStrategy);
        
        Path indexPath = Paths.get(indexDirectory);
        if (!Files.exists(indexPath)) {
            Files.createDirectories(indexPath);
            log.info("创建索引目录: {}", indexPath.toAbsolutePath());
        }
        
        loadExistingShards();
    }

    @PreDestroy
    public void shutdown() {
        log.info("关闭Lucene索引管理器...");
        
        for (IndexShard shard : shards.values()) {
            try {
                closeShard(shard);
            } catch (IOException e) {
                log.error("关闭索引分片失败: {}", shard.getPath(), e);
            }
        }
        
        shards.clear();
        log.info("Lucene索引管理器已关闭");
    }

    /**
     * 加载已存在的索引分片
     */
    private void loadExistingShards() throws IOException {
        Path indexPath = Paths.get(indexDirectory);
        
        try (var stream = Files.list(indexPath)) {
            stream.filter(Files::isDirectory)
                  .forEach(this::loadShard);
        }
        
        log.info("已加载 {} 个索引分片", shards.size());
    }

    /**
     * 加载单个索引分片
     */
    private void loadShard(Path shardPath) {
        try {
            String path = shardPath.toAbsolutePath().toString();
            IndexShard shard = openShard(path);
            shards.put(path, shard);
            log.info("加载索引分片: {}", path);
        } catch (IOException e) {
            log.error("加载索引分片失败: {}", shardPath, e);
        }
    }

    /**
     * 打开索引分片
     */
    private IndexShard openShard(String path) throws IOException {
        Directory directory = FSDirectory.open(Paths.get(path));
        
        IndexWriterConfig config = new IndexWriterConfig(chineseAnalyzer);
        config.setOpenMode(IndexWriterConfig.OpenMode.CREATE_OR_APPEND);
        config.setRAMBufferSizeMB(bufferSizeMB);
        config.setCommitOnClose(true);
        
        IndexWriter writer = new IndexWriter(directory, config);
        DirectoryReader reader = DirectoryReader.open(writer);
        IndexSearcher searcher = new IndexSearcher(reader);
        
        return IndexShard.builder()
            .path(path)
            .directory(directory)
            .writer(writer)
            .reader(reader)
            .searcher(searcher)
            .build();
    }

    /**
     * 关闭索引分片
     */
    private void closeShard(IndexShard shard) throws IOException {
        if (shard.getReader() != null) {
            shard.getReader().close();
        }
        if (shard.getWriter() != null) {
            shard.getWriter().close();
        }
        if (shard.getDirectory() != null) {
            shard.getDirectory().close();
        }
    }

    /**
     * 获取或创建索引分片
     * @param timestamp 日志时间戳，用于确定分片
     */
    private IndexShard getOrCreateShard(LocalDateTime timestamp) throws IOException {
        String shardPath = determineShardPath(timestamp);
        
        return shards.computeIfAbsent(shardPath, path -> {
            try {
                IndexShard shard = openShard(path);
                log.info("创建新索引分片: {}", path);
                return shard;
            } catch (IOException e) {
                log.error("创建索引分片失败: {}", path, e);
                throw new RuntimeException("无法创建索引分片: " + path, e);
            }
        });
    }

    /**
     * 根据时间戳确定分片路径
     */
    private String determineShardPath(LocalDateTime timestamp) {
        LocalDateTime time = timestamp != null ? timestamp : LocalDateTime.now();
        
        String shardName;
        switch (shardStrategy.toLowerCase()) {
            case "hourly":
                shardName = hourFormatter.format(time);
                break;
            case "monthly":
                shardName = monthFormatter.format(time);
                break;
            case "daily":
            default:
                shardName = dateFormatter.format(time);
                break;
        }
        
        return Paths.get(indexDirectory, shardName).toAbsolutePath().toString();
    }

    /**
     * 索引单条日志
     * @param entry 日志条目
     */
    public void indexLog(LogEntry entry) throws IOException {
        if (entry == null) {
            return;
        }

        indexLock.writeLock().lock();
        try {
            IndexShard shard = getOrCreateShard(entry.getTimestamp());
            
            Document doc = convertToDocument(entry);
            shard.getWriter().addDocument(doc);
            
            if (log.isDebugEnabled()) {
                log.debug("索引日志: {}", entry.getId());
            }
        } finally {
            indexLock.writeLock().unlock();
        }
    }

    /**
     * 批量索引日志
     * @param entries 日志条目列表
     */
    public void indexLogs(List<LogEntry> entries) throws IOException {
        if (entries == null || entries.isEmpty()) {
            return;
        }

        indexLock.writeLock().lock();
        try {
            ConcurrentHashMap<String, List<Document>> docsByShard = new ConcurrentHashMap<>();
            
            for (LogEntry entry : entries) {
                if (entry == null) {
                    continue;
                }
                
                String shardPath = determineShardPath(entry.getTimestamp());
                Document doc = convertToDocument(entry);
                
                docsByShard.computeIfAbsent(shardPath, k -> new java.util.ArrayList<>())
                           .add(doc);
            }
            
            for (var entry : docsByShard.entrySet()) {
                IndexShard shard = getOrCreateShard(LocalDateTime.now());
                shard.getWriter().addDocuments(entry.getValue());
            }
            
            log.info("批量索引完成，共 {} 条日志", entries.size());
        } finally {
            indexLock.writeLock().unlock();
        }
    }

    /**
     * 提交所有挂起的更改
     */
    public void commit() throws IOException {
        indexLock.writeLock().lock();
        try {
            for (IndexShard shard : shards.values()) {
                shard.getWriter().commit();
                refreshReader(shard);
            }
            log.debug("索引提交完成");
        } finally {
            indexLock.writeLock().unlock();
        }
    }

    /**
     * 刷新索引读取器
     */
    private void refreshReader(IndexShard shard) throws IOException {
        DirectoryReader newReader = DirectoryReader.openIfChanged(shard.getReader());
        if (newReader != null) {
            shard.getReader().close();
            shard.setReader(newReader);
            shard.setSearcher(new IndexSearcher(newReader));
        }
    }

    /**
     * 根据ID删除日志
     * @param id 日志ID
     */
    public void deleteLog(String id) throws IOException {
        if (id == null) {
            return;
        }

        indexLock.writeLock().lock();
        try {
            Term term = new Term(FieldNames.ID, id);
            for (IndexShard shard : shards.values()) {
                shard.getWriter().deleteDocuments(term);
            }
            log.info("删除日志: {}", id);
        } finally {
            indexLock.writeLock().unlock();
        }
    }

    /**
     * 根据查询条件删除日志
     * @param query 查询条件
     */
    public void deleteLogs(Query query) throws IOException {
        if (query == null) {
            return;
        }

        indexLock.writeLock().lock();
        try {
            for (IndexShard shard : shards.values()) {
                shard.getWriter().deleteDocuments(query);
            }
        } finally {
            indexLock.writeLock().unlock();
        }
    }

    /**
     * 将LogEntry转换为Lucene Document
     */
    private Document convertToDocument(LogEntry entry) {
        Document doc = new Document();
        
        doc.add(new StringField(FieldNames.ID, entry.getId(), Field.Store.YES));
        
        if (entry.getTimestamp() != null) {
            String timestampStr = entry.getTimestamp().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
            doc.add(new StringField(FieldNames.TIMESTAMP, timestampStr, Field.Store.YES));
            doc.add(new NumericDocValuesField(FieldNames.TIMESTAMP_SORT, 
                entry.getTimestamp().atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()));
        }
        
        if (entry.getLevel() != null) {
            doc.add(new StringField(FieldNames.LEVEL, entry.getLevel().getName(), Field.Store.YES));
        }
        
        if (entry.getApplication() != null) {
            doc.add(new StringField(FieldNames.APPLICATION, entry.getApplication(), Field.Store.YES));
        }
        
        if (entry.getModule() != null) {
            doc.add(new StringField(FieldNames.MODULE, entry.getModule(), Field.Store.YES));
        }
        
        if (entry.getThreadName() != null) {
            doc.add(new StringField(FieldNames.THREAD_NAME, entry.getThreadName(), Field.Store.YES));
        }
        
        if (entry.getClassName() != null) {
            doc.add(new StringField(FieldNames.CLASS_NAME, entry.getClassName(), Field.Store.YES));
        }
        
        if (entry.getMethodName() != null) {
            doc.add(new StringField(FieldNames.METHOD_NAME, entry.getMethodName(), Field.Store.YES));
        }
        
        if (entry.getLineNumber() != null) {
            doc.add(new IntPoint(FieldNames.LINE_NUMBER, entry.getLineNumber()));
            doc.add(new StoredField(FieldNames.LINE_NUMBER, entry.getLineNumber()));
        }
        
        if (entry.getMessage() != null) {
            doc.add(new TextField(FieldNames.MESSAGE, entry.getMessage(), Field.Store.YES));
        }
        
        if (entry.getExceptionStack() != null) {
            doc.add(new TextField(FieldNames.EXCEPTION_STACK, entry.getExceptionStack(), Field.Store.YES));
        }
        
        if (entry.getExceptionType() != null) {
            doc.add(new StringField(FieldNames.EXCEPTION_TYPE, entry.getExceptionType(), Field.Store.YES));
            doc.add(new StringField(FieldNames.IS_EXCEPTION, "true", Field.Store.NO));
        } else {
            doc.add(new StringField(FieldNames.IS_EXCEPTION, "false", Field.Store.NO));
        }
        
        if (entry.getExceptionMessage() != null) {
            doc.add(new TextField(FieldNames.EXCEPTION_MESSAGE, entry.getExceptionMessage(), Field.Store.YES));
        }
        
        if (entry.getSourceHost() != null) {
            doc.add(new StringField(FieldNames.SOURCE_HOST, entry.getSourceHost(), Field.Store.YES));
        }
        
        if (entry.getProcessId() != null) {
            doc.add(new StringField(FieldNames.PROCESS_ID, entry.getProcessId(), Field.Store.YES));
        }
        
        if (entry.getTraceId() != null) {
            doc.add(new StringField(FieldNames.TRACE_ID, entry.getTraceId(), Field.Store.YES));
        }
        
        if (entry.getSpanId() != null) {
            doc.add(new StringField(FieldNames.SPAN_ID, entry.getSpanId(), Field.Store.YES));
        }
        
        if (entry.getIndexedAt() != null) {
            String indexedStr = entry.getIndexedAt().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
            doc.add(new StringField(FieldNames.INDEXED_AT, indexedStr, Field.Store.YES));
        }
        
        if (entry.getProperties() != null && !entry.getProperties().isEmpty()) {
            entry.getProperties().forEach((key, value) -> {
                if (value != null) {
                    doc.add(new TextField("prop_" + key, value, Field.Store.YES));
                }
            });
        }
        
        return doc;
    }

    /**
     * 获取所有索引分片
     */
    public ConcurrentHashMap<String, IndexShard> getShards() {
        return shards;
    }

    /**
     * 获取索引统计信息
     */
    public IndexStats getStats() {
        long totalDocs = 0;
        long totalShards = shards.size();
        
        for (IndexShard shard : shards.values()) {
            try {
                totalDocs += shard.getReader().numDocs();
            } catch (Exception e) {
                log.error("获取分片文档数失败", e);
            }
        }
        
        return IndexStats.builder()
            .totalDocuments(totalDocs)
            .totalShards(totalShards)
            .indexDirectory(indexDirectory)
            .shardStrategy(shardStrategy)
            .build();
    }

    /**
     * 索引分片信息
     */
    @lombok.Builder
    @lombok.Data
    public static class IndexShard {
        private String path;
        private Directory directory;
        private IndexWriter writer;
        private DirectoryReader reader;
        private IndexSearcher searcher;
    }

    /**
     * 索引统计信息
     */
    @lombok.Builder
    @lombok.Data
    public static class IndexStats {
        private long totalDocuments;
        private long totalShards;
        private String indexDirectory;
        private String shardStrategy;
    }
}
