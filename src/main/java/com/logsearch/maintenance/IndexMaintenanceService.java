package com.logsearch.maintenance;

import com.logsearch.index.LuceneIndexManager;
import lombok.Builder;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.apache.lucene.index.DirectoryReader;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import javax.annotation.PostConstruct;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 索引维护服务
 * 负责索引的定时优化、清理过期索引、磁盘空间监控等
 * 
 * 重要改进：
 * 1. 添加了分布式锁（单机场景用ReentrantLock）
 * 2. 耗时操作改为异步执行
 * 3. 任务状态追踪
 */
@Slf4j
@Service
public class IndexMaintenanceService {

    @Autowired
    private LuceneIndexManager luceneIndexManager;

    /**
     * 索引根目录
     */
    @Value("${log.index.directory:./data/index}")
    private String indexDirectory;

    /**
     * 索引保留天数
     */
    @Value("${log.index.retention-days:30}")
    private int retentionDays;

    /**
     * 优化触发阈值（段数量）
     */
    @Value("${log.index.optimize-segment-threshold:10}")
    private int optimizeSegmentThreshold;

    /**
     * 最大索引大小（GB）
     */
    @Value("${log.index.max-size-gb:100}")
    private double maxSizeGB;

    /**
     * 全局维护锁 - 防止多个管理员同时执行维护操作
     */
    private final Lock maintenanceLock = new ReentrantLock(true);

    /**
     * 优化任务锁
     */
    private final Lock optimizeLock = new ReentrantLock(true);

    /**
     * 清理任务锁
     */
    private final Lock cleanupLock = new ReentrantLock(true);

    /**
     * 任务运行状态标志
     */
    private final AtomicBoolean optimizeRunning = new AtomicBoolean(false);
    private final AtomicBoolean cleanupRunning = new AtomicBoolean(false);
    private final AtomicBoolean maintenanceRunning = new AtomicBoolean(false);

    /**
     * 异步任务存储
     */
    private final ConcurrentHashMap<String, AsyncTask> asyncTasks = new ConcurrentHashMap<>();

    /**
     * 优化任务历史
     */
    private final List<OptimizationTask> optimizationHistory = new ArrayList<>();

    /**
     * 清理任务历史
     */
    private final List<CleanupTask> cleanupHistory = new ArrayList<>();

    /**
     * 索引分片统计
     */
    private final ConcurrentHashMap<String, ShardStats> shardStats = new ConcurrentHashMap<>();

    /**
     * 日期时间格式器
     */
    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    @PostConstruct
    public void init() {
        log.info("初始化索引维护服务，保留天数: {}, 最大大小: {}GB", retentionDays, maxSizeGB);
    }

    /**
     * 定时优化索引
     * 每天凌晨2点执行
     */
    @Scheduled(cron = "${log.index.optimize-cron:0 0 2 * * ?}")
    public void scheduledOptimize() {
        if (!optimizeRunning.compareAndSet(false, true)) {
            log.info("优化任务已在运行中，跳过本次调度");
            return;
        }

        try {
            log.info("开始定时索引优化任务");
            List<OptimizationTask> results = doOptimizeAllShards();
            log.info("定时索引优化任务完成，共优化 {} 个分片", results.size());
        } finally {
            optimizeRunning.set(false);
        }
    }

    /**
     * 定时清理过期索引
     * 每天凌晨3点执行
     */
    @Scheduled(cron = "${log.index.cleanup-cron:0 0 3 * * ?}")
    public void scheduledCleanup() {
        if (!cleanupRunning.compareAndSet(false, true)) {
            log.info("清理任务已在运行中，跳过本次调度");
            return;
        }

        try {
            log.info("开始定时索引清理任务");
            
            int expiredRemoved = doCleanupExpiredIndices();
            int oversizedRemoved = 0;
            
            if (getTotalIndexSizeGB() > maxSizeGB) {
                oversizedRemoved = doCleanupOversizedIndices();
            }
            
            log.info("定时索引清理任务完成，共清理 {} 个过期索引，{} 个超容索引", 
                expiredRemoved, oversizedRemoved);
        } finally {
            cleanupRunning.set(false);
        }
    }

    /**
     * 同步优化所有索引分片
     * 用于内部调用，已加锁
     */
    private List<OptimizationTask> doOptimizeAllShards() {
        if (!optimizeLock.tryLock()) {
            log.warn("无法获取优化锁，任务可能已在运行");
            return new ArrayList<>();
        }

        try {
            List<OptimizationTask> results = new ArrayList<>();
            
            var shards = luceneIndexManager.getShards();
            
            for (Map.Entry<String, LuceneIndexManager.IndexShard> entry : shards.entrySet()) {
                String path = entry.getKey();
                LuceneIndexManager.IndexShard shard = entry.getValue();
                
                OptimizationTask task = doOptimizeShard(path, shard);
                if (task != null) {
                    results.add(task);
                    synchronized (optimizationHistory) {
                        optimizationHistory.add(task);
                    }
                }
            }
            
            return results;
        } finally {
            optimizeLock.unlock();
        }
    }

    /**
     * 同步优化单个索引分片
     */
    private OptimizationTask doOptimizeShard(String path, LuceneIndexManager.IndexShard shard) {
        if (shard == null || shard.getWriter() == null) {
            return null;
        }

        LocalDateTime startTime = LocalDateTime.now();
        long beforeSize = getDirectorySize(path);
        int beforeSegmentCount = getSegmentCount(shard.getReader());

        try {
            if (beforeSegmentCount < optimizeSegmentThreshold) {
                log.debug("跳过优化，分片段数 {} 小于阈值 {}", beforeSegmentCount, optimizeSegmentThreshold);
                return null;
            }

            log.info("开始优化索引分片: {}", path);
            
            shard.getWriter().forceMerge(1);
            shard.getWriter().commit();

            refreshShardReader(shard);

            LocalDateTime endTime = LocalDateTime.now();
            long afterSize = getDirectorySize(path);
            int afterSegmentCount = getSegmentCount(shard.getReader());

            OptimizationTask task = OptimizationTask.builder()
                .shardPath(path)
                .startTime(startTime)
                .endTime(endTime)
                .beforeSizeBytes(beforeSize)
                .afterSizeBytes(afterSize)
                .beforeSegmentCount(beforeSegmentCount)
                .afterSegmentCount(afterSegmentCount)
                .success(true)
                .build();

            log.info("索引优化完成: {}, 段数: {} -> {}, 大小: {} -> {} bytes",
                path, beforeSegmentCount, afterSegmentCount, beforeSize, afterSize);

            return task;

        } catch (Exception e) {
            log.error("优化索引分片失败: {}", path, e);
            return OptimizationTask.builder()
                .shardPath(path)
                .startTime(startTime)
                .endTime(LocalDateTime.now())
                .success(false)
                .errorMessage(e.getMessage())
                .build();
        }
    }

    /**
     * 异步优化所有索引分片
     * 供外部API调用，立即返回任务ID
     */
    public String optimizeAllShardsAsync() {
        String taskId = "opt-" + System.currentTimeMillis();
        
        AsyncTask task = AsyncTask.builder()
            .id(taskId)
            .type(TaskType.OPTIMIZE)
            .status(TaskStatus.PENDING)
            .createTime(LocalDateTime.now())
            .build();
        
        asyncTasks.put(taskId, task);
        
        executeOptimizeAsync(taskId);
        
        return taskId;
    }

    @Async
    protected void executeOptimizeAsync(String taskId) {
        AsyncTask task = asyncTasks.get(taskId);
        if (task == null) return;

        if (!optimizeRunning.compareAndSet(false, true)) {
            task.setStatus(TaskStatus.FAILED);
            task.setMessage("优化任务已在运行中");
            log.warn("优化任务 {} 无法执行，已有任务在运行", taskId);
            return;
        }

        try {
            task.setStatus(TaskStatus.RUNNING);
            task.setStartTime(LocalDateTime.now());
            
            log.info("异步优化任务 {} 开始执行", taskId);
            
            List<OptimizationTask> results = doOptimizeAllShards();
            
            task.setStatus(TaskStatus.COMPLETED);
            task.setEndTime(LocalDateTime.now());
            task.setMessage("优化完成，共 " + results.size() + " 个分片");
            
            log.info("异步优化任务 {} 完成", taskId);
            
        } catch (Exception e) {
            task.setStatus(TaskStatus.FAILED);
            task.setEndTime(LocalDateTime.now());
            task.setMessage("优化失败: " + e.getMessage());
            log.error("异步优化任务 {} 失败", taskId, e);
        } finally {
            optimizeRunning.set(false);
        }
    }

    /**
     * 同步清理过期索引
     */
    private int doCleanupExpiredIndices() {
        if (!cleanupLock.tryLock()) {
            log.warn("无法获取清理锁，任务可能已在运行");
            return 0;
        }

        try {
            int removedCount = 0;
            LocalDateTime cutoffDate = LocalDateTime.now().minusDays(retentionDays);

            log.info("清理过期索引，截止日期: {}", cutoffDate);

            Path indexPath = Paths.get(indexDirectory);
            if (!Files.exists(indexPath)) {
                return 0;
            }

            try (var stream = Files.list(indexPath)) {
                var dirs = stream.filter(Files::isDirectory).toList();
                
                for (Path dir : dirs) {
                    if (isShardExpired(dir, cutoffDate)) {
                        boolean removed = removeIndexShard(dir);
                        if (removed) {
                            removedCount++;
                            
                            CleanupTask task = CleanupTask.builder()
                                .shardPath(dir.toString())
                                .cleanupTime(LocalDateTime.now())
                                .reason("过期")
                                .success(true)
                                .build();
                            
                            synchronized (cleanupHistory) {
                                cleanupHistory.add(task);
                            }
                            
                            log.info("已移除过期索引分片: {}", dir);
                        }
                    }
                }
            } catch (IOException e) {
                log.error("清理过期索引失败", e);
            }

            return removedCount;
        } finally {
            cleanupLock.unlock();
        }
    }

    /**
     * 同步清理超容索引
     */
    private int doCleanupOversizedIndices() {
        if (!cleanupLock.tryLock()) {
            log.warn("无法获取清理锁，任务可能已在运行");
            return 0;
        }

        try {
            int removedCount = 0;
            double currentSizeGB = getTotalIndexSizeGB();

            if (currentSizeGB <= maxSizeGB) {
                return 0;
            }

            log.info("索引总大小 {}GB 超过限制 {}GB，开始清理", currentSizeGB, maxSizeGB);

            Path indexPath = Paths.get(indexDirectory);
            if (!Files.exists(indexPath)) {
                return 0;
            }

            try {
                List<Path> shardDirs = new ArrayList<>();
                try (var stream = Files.list(indexPath)) {
                    shardDirs = stream.filter(Files::isDirectory)
                        .sorted((a, b) -> {
                            try {
                                BasicFileAttributes attrA = Files.readAttributes(a, BasicFileAttributes.class);
                                BasicFileAttributes attrB = Files.readAttributes(b, BasicFileAttributes.class);
                                return attrA.creationTime().compareTo(attrB.creationTime());
                            } catch (IOException e) {
                                return 0;
                            }
                        })
                        .toList();
                }

                for (Path dir : shardDirs) {
                    double sizeGB = getDirectorySizeGB(dir.toString());
                    boolean removed = removeIndexShard(dir);
                    
                    if (removed) {
                        removedCount++;
                        currentSizeGB -= sizeGB;
                        
                        CleanupTask task = CleanupTask.builder()
                            .shardPath(dir.toString())
                            .cleanupTime(LocalDateTime.now())
                            .reason("容量超限")
                            .success(true)
                            .build();
                        
                        synchronized (cleanupHistory) {
                            cleanupHistory.add(task);
                        }
                        
                        log.info("已移除超容索引分片: {}", dir);
                        
                        if (currentSizeGB <= maxSizeGB * 0.9) {
                            break;
                        }
                    }
                }

            } catch (IOException e) {
                log.error("清理超容索引失败", e);
            }

            return removedCount;
        } finally {
            cleanupLock.unlock();
        }
    }

    /**
     * 异步清理
     */
    public String cleanupAsync() {
        String taskId = "cleanup-" + System.currentTimeMillis();
        
        AsyncTask task = AsyncTask.builder()
            .id(taskId)
            .type(TaskType.CLEANUP)
            .status(TaskStatus.PENDING)
            .createTime(LocalDateTime.now())
            .build();
        
        asyncTasks.put(taskId, task);
        
        executeCleanupAsync(taskId);
        
        return taskId;
    }

    @Async
    protected void executeCleanupAsync(String taskId) {
        AsyncTask task = asyncTasks.get(taskId);
        if (task == null) return;

        if (!cleanupRunning.compareAndSet(false, true)) {
            task.setStatus(TaskStatus.FAILED);
            task.setMessage("清理任务已在运行中");
            log.warn("清理任务 {} 无法执行，已有任务在运行", taskId);
            return;
        }

        try {
            task.setStatus(TaskStatus.RUNNING);
            task.setStartTime(LocalDateTime.now());
            
            log.info("异步清理任务 {} 开始执行", taskId);
            
            int expiredRemoved = doCleanupExpiredIndices();
            int oversizedRemoved = 0;
            
            if (getTotalIndexSizeGB() > maxSizeGB) {
                oversizedRemoved = doCleanupOversizedIndices();
            }
            
            task.setStatus(TaskStatus.COMPLETED);
            task.setEndTime(LocalDateTime.now());
            task.setMessage("清理完成，过期: " + expiredRemoved + " 个, 超容: " + oversizedRemoved + " 个");
            
            log.info("异步清理任务 {} 完成", taskId);
            
        } catch (Exception e) {
            task.setStatus(TaskStatus.FAILED);
            task.setEndTime(LocalDateTime.now());
            task.setMessage("清理失败: " + e.getMessage());
            log.error("异步清理任务 {} 失败", taskId, e);
        } finally {
            cleanupRunning.set(false);
        }
    }

    /**
     * 同步执行完整维护
     */
    private MaintenanceResult doRunMaintenance() {
        if (!maintenanceLock.tryLock()) {
            log.warn("无法获取维护锁，任务可能已在运行");
            return null;
        }

        try {
            log.info("开始手动索引维护");
            
            LocalDateTime startTime = LocalDateTime.now();
            
            List<OptimizationTask> optimizationTasks = doOptimizeAllShards();
            int expiredRemoved = doCleanupExpiredIndices();
            int oversizedRemoved = 0;
            
            if (getTotalIndexSizeGB() > maxSizeGB) {
                oversizedRemoved = doCleanupOversizedIndices();
            }
            
            LocalDateTime endTime = LocalDateTime.now();
            
            log.info("手动索引维护完成");
            
            return MaintenanceResult.builder()
                .startTime(startTime)
                .endTime(endTime)
                .optimizationCount(optimizationTasks.size())
                .expiredRemoved(expiredRemoved)
                .oversizedRemoved(oversizedRemoved)
                .totalIndexSizeGB(getTotalIndexSizeGB())
                .build();
                
        } finally {
            maintenanceLock.unlock();
        }
    }

    /**
     * 异步执行完整维护
     */
    public String runMaintenanceAsync() {
        String taskId = "maintenance-" + System.currentTimeMillis();
        
        AsyncTask task = AsyncTask.builder()
            .id(taskId)
            .type(TaskType.MAINTENANCE)
            .status(TaskStatus.PENDING)
            .createTime(LocalDateTime.now())
            .build();
        
        asyncTasks.put(taskId, task);
        
        executeMaintenanceAsync(taskId);
        
        return taskId;
    }

    @Async
    protected void executeMaintenanceAsync(String taskId) {
        AsyncTask task = asyncTasks.get(taskId);
        if (task == null) return;

        if (!maintenanceRunning.compareAndSet(false, true)) {
            task.setStatus(TaskStatus.FAILED);
            task.setMessage("维护任务已在运行中");
            log.warn("维护任务 {} 无法执行，已有任务在运行", taskId);
            return;
        }

        try {
            task.setStatus(TaskStatus.RUNNING);
            task.setStartTime(LocalDateTime.now());
            
            log.info("异步维护任务 {} 开始执行", taskId);
            
            MaintenanceResult result = doRunMaintenance();
            
            task.setStatus(TaskStatus.COMPLETED);
            task.setEndTime(LocalDateTime.now());
            if (result != null) {
                task.setMessage("维护完成，优化: " + result.getOptimizationCount() + 
                    " 个, 清理: " + (result.getExpiredRemoved() + result.getOversizedRemoved()) + " 个");
            } else {
                task.setMessage("维护完成");
            }
            
            log.info("异步维护任务 {} 完成", taskId);
            
        } catch (Exception e) {
            task.setStatus(TaskStatus.FAILED);
            task.setEndTime(LocalDateTime.now());
            task.setMessage("维护失败: " + e.getMessage());
            log.error("异步维护任务 {} 失败", taskId, e);
        } finally {
            maintenanceRunning.set(false);
        }
    }

    /**
     * 获取异步任务状态
     */
    public AsyncTask getAsyncTaskStatus(String taskId) {
        return asyncTasks.get(taskId);
    }

    /**
     * 获取所有异步任务
     */
    public List<AsyncTask> getAllAsyncTasks() {
        return new ArrayList<>(asyncTasks.values());
    }

    /**
     * 检查分片是否过期
     */
    private boolean isShardExpired(Path dir, LocalDateTime cutoffDate) {
        String dirName = dir.getFileName().toString();
        
        try {
            LocalDateTime shardDate = LocalDateTime.parse(dirName + " 00:00:00", 
                DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
            return shardDate.isBefore(cutoffDate);
        } catch (Exception e) {
            try {
                BasicFileAttributes attr = Files.readAttributes(dir, BasicFileAttributes.class);
                LocalDateTime creationTime = LocalDateTime.ofInstant(
                    attr.creationTime().toInstant(), ZoneId.systemDefault());
                return creationTime.isBefore(cutoffDate);
            } catch (IOException ex) {
                return false;
            }
        }
    }

    /**
     * 移除索引分片
     */
    private boolean removeIndexShard(Path dir) {
        try {
            var shards = luceneIndexManager.getShards();
            String path = dir.toAbsolutePath().toString();
            
            LuceneIndexManager.IndexShard shard = shards.remove(path);
            if (shard != null) {
                try {
                    if (shard.getReader() != null) shard.getReader().close();
                    if (shard.getWriter() != null) shard.getWriter().close();
                    if (shard.getDirectory() != null) shard.getDirectory().close();
                } catch (IOException e) {
                    log.warn("关闭分片时出错: {}", path, e);
                }
            }
            
            deleteDirectory(dir);
            
            return true;
        } catch (Exception e) {
            log.error("移除索引分片失败: {}", dir, e);
            return false;
        }
    }

    /**
     * 递归删除目录
     */
    private void deleteDirectory(Path path) throws IOException {
        if (Files.isDirectory(path)) {
            try (var stream = Files.list(path)) {
                var entries = stream.toList();
                for (Path entry : entries) {
                    deleteDirectory(entry);
                }
            }
        }
        Files.delete(path);
    }

    /**
     * 刷新分片读取器
     */
    private void refreshShardReader(LuceneIndexManager.IndexShard shard) throws IOException {
        DirectoryReader newReader = DirectoryReader.openIfChanged(shard.getReader());
        if (newReader != null) {
            shard.getReader().close();
            shard.setReader(newReader);
            shard.setSearcher(new org.apache.lucene.search.IndexSearcher(newReader));
        }
    }

    /**
     * 获取目录大小
     */
    private long getDirectorySize(String path) {
        try {
            Path dir = Paths.get(path);
            if (!Files.exists(dir)) {
                return 0;
            }
            return Files.walk(dir)
                .filter(Files::isRegularFile)
                .mapToLong(p -> {
                    try {
                        return Files.size(p);
                    } catch (IOException e) {
                        return 0;
                    }
                })
                .sum();
        } catch (IOException e) {
            return 0;
        }
    }

    /**
     * 获取目录大小（GB）
     */
    private double getDirectorySizeGB(String path) {
        return (double) getDirectorySize(path) / (1024 * 1024 * 1024);
    }

    /**
     * 获取总索引大小（GB）
     */
    public double getTotalIndexSizeGB() {
        return getDirectorySizeGB(indexDirectory);
    }

    /**
     * 获取段数量
     */
    private int getSegmentCount(DirectoryReader reader) {
        if (reader == null) {
            return 0;
        }
        return reader.leaves().size();
    }

    /**
     * 获取优化历史
     */
    public List<OptimizationTask> getOptimizationHistory() {
        synchronized (optimizationHistory) {
            return new ArrayList<>(optimizationHistory);
        }
    }

    /**
     * 获取清理历史
     */
    public List<CleanupTask> getCleanupHistory() {
        synchronized (cleanupHistory) {
            return new ArrayList<>(cleanupHistory);
        }
    }

    /**
     * 获取分片统计
     */
    public Map<String, ShardStats> getShardStats() {
        var shards = luceneIndexManager.getShards();
        
        for (Map.Entry<String, LuceneIndexManager.IndexShard> entry : shards.entrySet()) {
            String path = entry.getKey();
            LuceneIndexManager.IndexShard shard = entry.getValue();
            
            ShardStats stats = ShardStats.builder()
                .path(path)
                .sizeBytes(getDirectorySize(path))
                .documentCount(shard.getReader() != null ? shard.getReader().numDocs() : 0)
                .segmentCount(getSegmentCount(shard.getReader()))
                .build();
            
            shardStats.put(path, stats);
        }
        
        return new ConcurrentHashMap<>(shardStats);
    }

    /**
     * 获取维护服务状态
     */
    public MaintenanceStatus getStatus() {
        return MaintenanceStatus.builder()
            .retentionDays(retentionDays)
            .maxSizeGB(maxSizeGB)
            .optimizeSegmentThreshold(optimizeSegmentThreshold)
            .totalIndexSizeGB(getTotalIndexSizeGB())
            .shardCount(luceneIndexManager.getShards().size())
            .optimizationHistoryCount(optimizationHistory.size())
            .cleanupHistoryCount(cleanupHistory.size())
            .optimizeRunning(optimizeRunning.get())
            .cleanupRunning(cleanupRunning.get())
            .maintenanceRunning(maintenanceRunning.get())
            .build();
    }

    /**
     * 同步API（向后兼容）
     */
    public List<OptimizationTask> optimizeAllShards() {
        return doOptimizeAllShards();
    }

    public int cleanupExpiredIndices() {
        return doCleanupExpiredIndices();
    }

    public int cleanupOversizedIndices() {
        return doCleanupOversizedIndices();
    }

    public MaintenanceResult runMaintenance() {
        return doRunMaintenance();
    }

    /**
     * 任务类型
     */
    public enum TaskType {
        OPTIMIZE,
        CLEANUP,
        MAINTENANCE
    }

    /**
     * 任务状态
     */
    public enum TaskStatus {
        PENDING,
        RUNNING,
        COMPLETED,
        FAILED
    }

    /**
     * 异步任务
     */
    @Data
    @Builder
    public static class AsyncTask {
        private String id;
        private TaskType type;
        private TaskStatus status;
        private LocalDateTime createTime;
        private LocalDateTime startTime;
        private LocalDateTime endTime;
        private String message;
    }

    /**
     * 优化任务
     */
    @Data
    @Builder
    public static class OptimizationTask {
        private String shardPath;
        private LocalDateTime startTime;
        private LocalDateTime endTime;
        private long beforeSizeBytes;
        private long afterSizeBytes;
        private int beforeSegmentCount;
        private int afterSegmentCount;
        private boolean success;
        private String errorMessage;
    }

    /**
     * 清理任务
     */
    @Data
    @Builder
    public static class CleanupTask {
        private String shardPath;
        private LocalDateTime cleanupTime;
        private String reason;
        private boolean success;
        private String errorMessage;
    }

    /**
     * 分片统计
     */
    @Data
    @Builder
    public static class ShardStats {
        private String path;
        private long sizeBytes;
        private int documentCount;
        private int segmentCount;
    }

    /**
     * 维护结果
     */
    @Data
    @Builder
    public static class MaintenanceResult {
        private LocalDateTime startTime;
        private LocalDateTime endTime;
        private int optimizationCount;
        private int expiredRemoved;
        private int oversizedRemoved;
        private double totalIndexSizeGB;
    }

    /**
     * 维护服务状态
     */
    @Data
    @Builder
    public static class MaintenanceStatus {
        private int retentionDays;
        private double maxSizeGB;
        private int optimizeSegmentThreshold;
        private double totalIndexSizeGB;
        private int shardCount;
        private int optimizationHistoryCount;
        private int cleanupHistoryCount;
        private boolean optimizeRunning;
        private boolean cleanupRunning;
        private boolean maintenanceRunning;
    }
}
