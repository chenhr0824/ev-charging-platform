package com.evcharging.monitoring.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 定时扫描默认关闭，避免本地启动与测试时反复扫描。
 * 打开方式：application.yml 或环境变量设置 monitoring.scan.enabled=true。
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "monitoring.scan.enabled", havingValue = "true")
public class MonitoringSchedulingConfig {
}