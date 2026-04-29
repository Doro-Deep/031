package com.logsearch.controller;

import com.logsearch.index.IndexService;
import com.logsearch.index.LuceneIndexManager;
import com.logsearch.maintenance.IndexMaintenanceService;
import com.logsearch.model.ApiResponse;
import com.logsearch.model.Permission;
import com.logsearch.security.RequirePermission;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 维护控制器
 * 提供索引维护、系统管理等接口
 */
@Slf4j
@RestController
@RequestMapping("/api/maintenance")
public class MaintenanceController {

    @Autowired
    private IndexMaintenanceService maintenanceService;

    @Autowired
    private LuceneIndexManager luceneIndexManager;

    @Autowired
    private IndexService indexService;

    /**
     * 获取维护服务状态
     */
    @GetMapping("/status")
    @RequirePermission(Permission.MANAGE_INDEX)
    public ApiResponse<IndexMaintenanceService.MaintenanceStatus> getStatus() {
        IndexMaintenanceService.MaintenanceStatus status = maintenanceService.getStatus();
        return ApiResponse.success(status);
    }

    /**
     * 获取索引统计
     */
    @GetMapping("/index-stats")
    @RequirePermission(Permission.MANAGE_INDEX)
    public ApiResponse<LuceneIndexManager.IndexStats> getIndexStats() {
        LuceneIndexManager.IndexStats stats = luceneIndexManager.getStats();
        return ApiResponse.success(stats);
    }

    /**
     * 获取分片统计
     */
    @GetMapping("/shard-stats")
    @RequirePermission(Permission.MANAGE_INDEX)
    public ApiResponse<Map<String, IndexMaintenanceService.ShardStats>> getShardStats() {
        Map<String, IndexMaintenanceService.ShardStats> stats = maintenanceService.getShardStats();
        return ApiResponse.success(stats);
    }

    /**
     * 执行手动维护
     */
    @PostMapping("/run")
    @RequirePermission(Permission.MANAGE_INDEX)
    public ApiResponse<IndexMaintenanceService.MaintenanceResult> runMaintenance() {
        log.info("执行手动维护任务");
        IndexMaintenanceService.MaintenanceResult result = maintenanceService.runMaintenance();
        return ApiResponse.success(result, "维护任务执行完成");
    }

    /**
     * 优化索引
     */
    @PostMapping("/optimize")
    @RequirePermission(Permission.MANAGE_INDEX)
    public ApiResponse<List<IndexMaintenanceService.OptimizationTask>> optimize() {
        log.info("执行索引优化");
        List<IndexMaintenanceService.OptimizationTask> tasks = maintenanceService.optimizeAllShards();
        return ApiResponse.success(tasks, "优化任务执行完成");
    }

    /**
     * 清理过期索引
     */
    @PostMapping("/cleanup-expired")
    @RequirePermission(Permission.MANAGE_INDEX)
    public ApiResponse<Integer> cleanupExpired() {
        log.info("执行过期索引清理");
        int count = maintenanceService.cleanupExpiredIndices();
        return ApiResponse.success(count, "已清理 " + count + " 个过期索引分片");
    }

    /**
     * 提交索引
     */
    @PostMapping("/commit")
    @RequirePermission(Permission.MANAGE_INDEX)
    public ApiResponse<String> commit() {
        log.info("提交索引更改");
        indexService.commit();
        return ApiResponse.success("索引已提交");
    }

    /**
     * 获取优化历史
     */
    @GetMapping("/optimization-history")
    @RequirePermission(Permission.MANAGE_INDEX)
    public ApiResponse<List<IndexMaintenanceService.OptimizationTask>> getOptimizationHistory() {
        List<IndexMaintenanceService.OptimizationTask> history = maintenanceService.getOptimizationHistory();
        return ApiResponse.success(history);
    }

    /**
     * 获取清理历史
     */
    @GetMapping("/cleanup-history")
    @RequirePermission(Permission.MANAGE_INDEX)
    public ApiResponse<List<IndexMaintenanceService.CleanupTask>> getCleanupHistory() {
        List<IndexMaintenanceService.CleanupTask> history = maintenanceService.getCleanupHistory();
        return ApiResponse.success(history);
    }

    /**
     * 获取索引服务状态
     */
    @GetMapping("/index-service-status")
    @RequirePermission(Permission.MANAGE_INDEX)
    public ApiResponse<IndexService.IndexServiceStatus> getIndexServiceStatus() {
        IndexService.IndexServiceStatus status = indexService.getStatus();
        return ApiResponse.success(status);
    }
}
