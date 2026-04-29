package com.logsearch.index;

import lombok.extern.slf4j.Slf4j;
import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.Tokenizer;
import org.apache.lucene.analysis.core.LowerCaseFilter;
import org.apache.lucene.analysis.core.StopFilter;
import org.apache.lucene.analysis.en.EnglishPossessiveFilter;
import org.apache.lucene.analysis.en.PorterStemFilter;
import org.apache.lucene.analysis.miscellaneous.ASCIIFoldingFilter;
import org.apache.lucene.analysis.standard.StandardTokenizer;
import org.apache.lucene.analysis.util.CharArraySet;
import org.springframework.stereotype.Component;
import org.wltea.analyzer.lucene.IKTokenizer;

import java.util.Arrays;
import java.util.List;

/**
 * 中文分词器
 * 基于IK分词器实现，支持中英文混合分词
 * 同时提供标准分词器作为备选
 */
@Slf4j
@Component
public class ChineseAnalyzer extends Analyzer {

    /**
     * 中文停用词
     */
    private static final List<String> CHINESE_STOP_WORDS = Arrays.asList(
        "的", "了", "和", "是", "就", "都", "而", "及", "与", "着",
        "或", "一个", "没有", "我们", "你们", "他们", "它们", "这个",
        "那个", "什么", "怎么", "为什么", "哪", "谁", "多少", "几",
        "啊", "吧", "呢", "吗", "呀", "哦", "嗯", "哈", "啦", "呗"
    );

    /**
     * 英文停用词
     */
    private static final List<String> ENGLISH_STOP_WORDS = Arrays.asList(
        "a", "an", "and", "the", "of", "in", "for", "to", "is", "are",
        "was", "were", "be", "been", "being", "have", "has", "had", "do",
        "does", "did", "will", "would", "could", "should", "may", "might",
        "must", "can", "this", "that", "these", "those", "it", "its",
        "on", "at", "by", "with", "about", "into", "through", "during",
        "before", "after", "above", "below", "between", "under", "again",
        "further", "then", "once", "here", "there", "when", "where",
        "why", "how", "all", "each", "few", "more", "most", "other",
        "some", "such", "no", "nor", "not", "only", "own", "same", "so",
        "than", "too", "very", "s", "t", "just", "don", "now"
    );

    /**
     * 停用词集合
     */
    private final CharArraySet stopWords;

    /**
     * 是否启用IK分词器
     */
    private boolean useIKAnalyzer;

    /**
     * 是否启用词干提取
     */
    private boolean enableStemming;

    public ChineseAnalyzer() {
        this.stopWords = buildStopWords();
        this.useIKAnalyzer = true;
        this.enableStemming = true;
    }

    public ChineseAnalyzer(boolean useIKAnalyzer, boolean enableStemming) {
        this.stopWords = buildStopWords();
        this.useIKAnalyzer = useIKAnalyzer;
        this.enableStemming = enableStemming;
    }

    /**
     * 构建停用词集合
     */
    private CharArraySet buildStopWords() {
        CharArraySet set = new CharArraySet(CHINESE_STOP_WORDS.size() + ENGLISH_STOP_WORDS.size(), true);
        set.addAll(CHINESE_STOP_WORDS);
        set.addAll(ENGLISH_STOP_WORDS);
        return set;
    }

    @Override
    protected TokenStreamComponents createComponents(String fieldName) {
        Tokenizer tokenizer;
        TokenStream tokenStream;

        if (useIKAnalyzer) {
            tokenizer = new IKTokenizer(true);
            tokenStream = tokenizer;
        } else {
            tokenizer = new StandardTokenizer();
            tokenStream = new LowerCaseFilter(tokenizer);
            tokenStream = new ASCIIFoldingFilter(tokenStream);
        }

        if (!isKeywordField(fieldName)) {
            tokenStream = new StopFilter(tokenStream, stopWords);
            
            if (enableStemming && useIKAnalyzer) {
                tokenStream = new EnglishPossessiveFilter(tokenStream);
                tokenStream = new PorterStemFilter(tokenStream);
            } else if (enableStemming) {
                tokenStream = new PorterStemFilter(tokenStream);
            }
        }

        return new TokenStreamComponents(tokenizer, tokenStream);
    }

    /**
     * 判断是否是关键字段（不需要分词）
     */
    private boolean isKeywordField(String fieldName) {
        if (fieldName == null) {
            return false;
        }
        
        String lowerName = fieldName.toLowerCase();
        
        return lowerName.equals("id") ||
               lowerName.equals("level") ||
               lowerName.equals("application") ||
               lowerName.equals("module") ||
               lowerName.equals("threadname") ||
               lowerName.equals("classname") ||
               lowerName.equals("methodname") ||
               lowerName.equals("sourcehost") ||
               lowerName.equals("processid") ||
               lowerName.equals("traceid") ||
               lowerName.equals("spanid") ||
               lowerName.equals("exceptiontype");
    }

    /**
     * 获取停用词集合
     */
    public CharArraySet getStopWords() {
        return CharArraySet.unmodifiableSet(stopWords);
    }

    /**
     * 添加自定义停用词
     */
    public void addStopWords(List<String> words) {
        if (words != null) {
            stopWords.addAll(words);
        }
    }

    /**
     * 移除停用词
     */
    public void removeStopWords(List<String> words) {
        if (words != null) {
            for (String word : words) {
                stopWords.remove(word);
            }
        }
    }

    public boolean isUseIKAnalyzer() {
        return useIKAnalyzer;
    }

    public void setUseIKAnalyzer(boolean useIKAnalyzer) {
        this.useIKAnalyzer = useIKAnalyzer;
    }

    public boolean isEnableStemming() {
        return enableStemming;
    }

    public void setEnableStemming(boolean enableStemming) {
        this.enableStemming = enableStemming;
    }
}
