package com.logsearch.controller;

import com.logsearch.index.IndexService;
import com.logsearch.index.LuceneIndexManager;
import com.logsearch.maintenance.IndexMaintenanceService;
import com.logsearch.model.ApiResponse;
import com.logsearch.model.Permission;
import com.logsearch.security.RequirePermission;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 维护控制器
 * 提供索引维护、系统管理等接口
 * 
 * 重要改进：
 * 1. 耗时操作改为异步执行
 * 2. 添加锁机制防止并发
 * 3. 任务状态追踪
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
     * 执行手动维护（异步）
     * 立即返回任务ID，后台执行
     */
    @PostMapping("/run")
    @RequirePermission(Permission.MANAGE_INDEX)
    public ApiResponse<TaskResponse> runMaintenanceAsync() {
        log.info("收到异步维护任务请求");
        
        IndexMaintenanceService.MaintenanceStatus status = maintenanceService.getStatus();
        
        if (status.isMaintenanceRunning()) {
            return ApiResponse.badRequest("维护任务已在运行中，请等待完成");
        }
        
        String taskId = maintenanceService.runMaintenanceAsync();
        
        log.info("异步维护任务已创建: {}", taskId);
        
        TaskResponse response = TaskResponse.builder()
            .taskId(taskId)
            .message("维护任务已提交，正在后台执行")
            .build();
        
        return ApiResponse.success(response);
    }

    /**
     * 执行索引优化（异步）
     */
    @PostMapping("/optimize")
    @RequirePermission(Permission.MANAGE_INDEX)
    public ApiResponse<TaskResponse> optimizeAsync() {
        log.info("收到异步优化任务请求");
        
        IndexMaintenanceService.MaintenanceStatus status = maintenanceService.getStatus();
        
        if (status.isOptimizeRunning()) {
            return ApiResponse.badRequest("优化任务已在运行中，请等待完成");
        }
        
        String taskId = maintenanceService.optimizeAllShardsAsync();
        
        log.info("异步优化任务已创建: {}", taskId);
        
        TaskResponse response = TaskResponse.builder()
            .taskId(taskId)
            .message("优化任务已提交，正在后台执行")
            .build();
        
        return ApiResponse.success(response);
    }

    /**
     * 执行清理（异步）
     */
    @PostMapping("/cleanup")
    @RequirePermission(Permission.MANAGE_INDEX)
    public ApiResponse<TaskResponse> cleanupAsync() {
        log.info("收到异步清理任务请求");
        
        IndexMaintenanceService.MaintenanceStatus status = maintenanceService.getStatus();
        
        if (status.isCleanupRunning()) {
            return ApiResponse.badRequest("清理任务已在运行中，请等待完成");
        }
        
        String taskId = maintenanceService.cleanupAsync();
        
        log.info("异步清理任务已创建: {}", taskId);
        
        TaskResponse response = TaskResponse.builder()
            .taskId(taskId)
            .message("清理任务已提交，正在后台执行")
            .build();
        
        return ApiResponse.success(response);
    }

    /**
     * 获取异步任务状态
     */
    @GetMapping("/task/{taskId}")
    @RequirePermission(Permission.MANAGE_INDEX)
    public ApiResponse<IndexMaintenanceService.AsyncTask> getTaskStatus(@PathVariable String taskId) {
        if (taskId == null || taskId.trim().isEmpty()) {
            return ApiResponse.badRequest("任务ID不能为空");
        }
        
        IndexMaintenanceService.AsyncTask task = maintenanceService.getAsyncTaskStatus(taskId);
        
        if (task == null) {
            return ApiResponse.notFound("任务不存在");
        }
        
        return ApiResponse.success(task);
    }

    /**
     * 获取所有异步任务
     */
    @GetMapping("/tasks")
    @RequirePermission(Permission.MANAGE_INDEX)
    public ApiResponse<List<IndexMaintenanceService.AsyncTask>> getAllTasks() {
        List<IndexMaintenanceService.AsyncTask> tasks = maintenanceService.getAllAsyncTasks();
        return ApiResponse.success(tasks);
    }

    /**
     * 提交索引更改（同步）
     * 这个操作相对较快，可以同步执行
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

    /**
     * 任务响应
     */
    @Data
    @lombok.Builder
    public static class TaskResponse {
        private String taskId;
        private String message;
    }
}
