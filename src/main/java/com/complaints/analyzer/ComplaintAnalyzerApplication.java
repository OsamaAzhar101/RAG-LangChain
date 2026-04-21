package com.complaints.analyzer;

import com.complaints.analyzer.config.RagProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(RagProperties.class)
public class ComplaintAnalyzerApplication {

    public static void main(String[] args) {
        SpringApplication.run(ComplaintAnalyzerApplication.class, args);
    }
}
