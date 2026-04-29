package com.logsearch.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.wltea.analyzer.lucene.IKAnalyzer;

/**
 * Lucene配置类
 * 配置Lucene相关的Bean
 */
@Slf4j
@Configuration
public class LuceneConfig {

    /**
     * 配置IK中文分词器
     * @return IKAnalyzer实例
     */
    @Bean
    public IKAnalyzer ikAnalyzer() {
        log.info("初始化IK中文分词器");
        return new IKAnalyzer(true);
    }
}
