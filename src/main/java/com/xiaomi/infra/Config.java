package com.xiaomi.infra;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * 读取 classpath 下的 db.properties；同名配置可用环境变量覆盖。
 */
public final class Config {

    private final Properties props = new Properties();

    public Config() {
        try (InputStream in = Config.class.getClassLoader().getResourceAsStream("db.properties")) {
            if (in == null) {
                throw new IllegalStateException("找不到 db.properties");
            }
            props.load(in);
        } catch (IOException e) {
            throw new IllegalStateException("读取 db.properties 失败", e);
        }
    }

    /** 先看环境变量 envName，非空则用；否则用 db.properties 里的 key。 */
    public String get(String key, String envName) {
        String fromEnv = System.getenv(envName);
        if (fromEnv != null && !fromEnv.isBlank()) {
            return fromEnv;
        }
        String value = props.getProperty(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("缺少配置：" + key);
        }
        return value;
    }

    public int getInt(String key, int defaultValue) {
        String value = props.getProperty(key);
        return value == null || value.isBlank() ? defaultValue : Integer.parseInt(value.trim());
    }
}
