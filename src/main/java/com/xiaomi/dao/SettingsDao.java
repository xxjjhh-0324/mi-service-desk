package com.xiaomi.dao;

import java.util.Map;

/** settings 表只读访问（派单权重、排队 aging 上限等开关），JDBC 实现见 SettingsDaoImpl。 */
public interface SettingsDao {

    /** 全部键值，key → value。 */
    Map<String, String> findAll();
}