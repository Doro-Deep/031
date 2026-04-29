package com.logsearch.controller;

import com.logsearch.export.LogExportService;
import com.logsearch.model.ApiResponse;
import com.logsearch.model.Permission;
import com.logsearch.model.SearchRequest;
import com.logsearch.security.RequirePermission;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * 导出控制器
 * 提供日志导出相关接口
 */
@Slf4j
@RestController
@RequestMapping("/api/export")
public class ExportController {

    @Autowired
    private LogExportService exportService;

    /**
     * 创建异步导出任务
     */
    @PostMapping("/task")
    @RequirePermission(Permission.EXPORT_LOGS)
    public ApiResponse<String> createExportTask(@RequestBody ExportRequest request) {
        if (request == null) {
            return ApiResponse.badRequest("请求参数不能为空");
        }

        LogExportService.ExportFormat format;
        try {
            format = LogExportService.ExportFormat.valueOf(
                request.getFormat() != null ? request.getFormat().toUpperCase() : "CSV"
            );
        } catch (IllegalArgumentException e) {
            return ApiResponse.badRequest("不支持的导出格式，支持: CSV, JSON, TXT");
        }

        SearchRequest searchRequest = request.getSearchRequest();
        if (searchRequest == null) {
            searchRequest = SearchRequest.builder().build();
        }

        String taskId = exportService.createExportTask(searchRequest, format);
        
        return ApiResponse.success(taskId, "导出任务已创建，任务ID: " + taskId);
    }

    /**
     * 获取导出任务状态
     */
    @GetMapping("/task/{taskId}")
    @RequirePermission(Permission.EXPORT_LOGS)
    public ApiResponse<LogExportService.ExportTask> getTaskStatus(@PathVariable String taskId) {
        if (taskId == null || taskId.trim().isEmpty()) {
            return ApiResponse.badRequest("任务ID不能为空");
        }

        LogExportService.ExportTask task = exportService.getTaskStatus(taskId);
        
        if (task != null) {
            return ApiResponse.success(task);
        } else {
            return ApiResponse.notFound("任务不存在");
        }
    }

    /**
     * 获取所有导出任务
     */
    @GetMapping("/tasks")
    @RequirePermission(Permission.EXPORT_LOGS)
    public ApiResponse<List<LogExportService.ExportTask>> getAllTasks() {
        List<LogExportService.ExportTask> tasks = exportService.getAllTasks();
        return ApiResponse.success(tasks);
    }

    /**
     * 下载导出文件
     */
    @GetMapping("/download/{taskId}")
    @RequirePermission(Permission.EXPORT_LOGS)
    public ResponseEntity<Resource> downloadFile(@PathVariable String taskId) {
        if (taskId == null || taskId.trim().isEmpty()) {
            return ResponseEntity.badRequest().build();
        }

        LogExportService.ExportTask task = exportService.getTaskStatus(taskId);
        
        if (task == null) {
            return ResponseEntity.notFound().build();
        }

        if (task.getStatus() != LogExportService.ExportStatus.COMPLETED) {
            return ResponseEntity.status(400).body(null);
        }

        String filePath = task.getFilePath();
        if (filePath == null) {
            return ResponseEntity.notFound().build();
        }

        try {
            Path path = Paths.get(filePath);
            Resource resource = new UrlResource(path.toUri());

            if (!resource.exists()) {
                return ResponseEntity.notFound().build();
            }

            String fileName = task.getFileName() != null ? task.getFileName() : "export_" + taskId;
            
            return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, 
                    "attachment; filename=\"" + java.net.URLEncoder.encode(fileName, "UTF-8") + "\"")
                .body(resource);

        } catch (Exception e) {
            log.error("下载文件失败: {}", taskId, e);
            return ResponseEntity.internalServerError().build();
        }
    }

    /**
     * 删除导出任务
     */
    @DeleteMapping("/task/{taskId}")
    @RequirePermission(Permission.EXPORT_LOGS)
    public ApiResponse<String> deleteTask(@PathVariable String taskId) {
        if (taskId == null || taskId.trim().isEmpty()) {
            return ApiResponse.badRequest("任务ID不能为空");
        }

        boolean success = exportService.deleteTask(taskId);
        
        if (success) {
            return ApiResponse.success("任务已删除");
        } else {
            return ApiResponse.notFound("任务不存在");
        }
    }

    /**
     * 同步导出（小数据量）
     */
    @PostMapping("/sync")
    @RequirePermission(Permission.EXPORT_LOGS)
    public ApiResponse<LogExportService.ExportResult> exportSync(
            @RequestBody ExportRequest request) {
        
        if (request == null || request.getLogs() == null || request.getLogs().isEmpty()) {
            return ApiResponse.badRequest("日志列表不能为空");
        }

        LogExportService.ExportFormat format;
        try {
            format = LogExportService.ExportFormat.valueOf(
                request.getFormat() != null ? request.getFormat().toUpperCase() : "CSV"
            );
        } catch (IllegalArgumentException e) {
            return ApiResponse.badRequest("不支持的导出格式，支持: CSV, JSON, TXT");
        }

        LogExportService.ExportResult result = exportService.exportSync(request.getLogs(), format);
        
        if (result.isSuccess()) {
            return ApiResponse.success(result);
        } else {
            return ApiResponse.error(result.getMessage());
        }
    }

    /**
     * 导出请求
     */
    @Data
    public static class ExportRequest {
        private String format;
        private SearchRequest searchRequest;
        private List<com.logsearch.model.LogEntry> logs;
    }
}
