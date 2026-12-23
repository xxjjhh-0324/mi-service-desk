package com.xiaomi.infra;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import javax.sql.DataSource;

/**
 * 按配置创建连接池。不做静态单例，由启动监听器持有并放进 ServletContext。
 */
public final class DataSourceFactory {

    private DataSourceFactory() {
    }

    /** 必须显式指定驱动类：Web 容器里 DriverManager 找不到自动注册的驱动。 */
    private static final String DRIVER_CLASS = "com.mysql.cj.jdbc.Driver";

    public static DataSource create(Config config) {
        HikariConfig hikari = new HikariConfig();
        hikari.setDriverClassName(DRIVER_CLASS);
        hikari.setJdbcUrl(config.get("db.url", "DB_URL"));
        hikari.setUsername(config.get("db.user", "DB_USER"));
        hikari.setPassword(config.get("db.password", "DB_PASSWORD"));
        hikari.setMaximumPoolSize(config.getInt("db.pool.maxSize", 10));
        hikari.setMinimumIdle(config.getInt("db.pool.minIdle", 2));
        hikari.setPoolName("mi-service-desk");
        return new HikariDataSource(hikari);
    }
}
