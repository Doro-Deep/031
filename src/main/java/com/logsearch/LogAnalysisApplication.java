package com.logsearch;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 高性能日志实时检索与分析系统
 * 主应用启动类
 * 
 * 功能特性：
 * - 海量日志实时接入
 * - 分词索引构建
 * - 多条件快速检索
 * - 日志按级别分类
 * - 异常模式匹配
 * - 日志批量导出
 * - 索引定时维护清理
 * - 权限分级控制
 */
@SpringBootApplication
@EnableScheduling
@EnableAsync
public class LogAnalysisApplication {

    public static void main(String[] args) {
        System.out.println("================================================");
        System.out.println("  高性能日志实时检索与分析系统");
        System.out.println("  High-Performance Log Analysis System");
        System.out.println("================================================");
        System.out.println();
        
        SpringApplication.run(LogAnalysisApplication.class, args);
        
        System.out.println();
        System.out.println("================================================");
        System.out.println("  系统启动成功！");
        System.out.println("  访问地址: http://localhost:8080");
        System.out.println("================================================");
    }
}
