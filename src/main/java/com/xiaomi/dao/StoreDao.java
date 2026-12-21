package com.xiaomi.dao;

import com.xiaomi.model.Store;

import java.util.List;
import java.util.Optional;

/** 门店数据访问接口，JDBC 实现见 StoreDaoImpl。 */
public interface StoreDao {

    List<Store> findAll();

    Optional<Store> findById(long id);
}
