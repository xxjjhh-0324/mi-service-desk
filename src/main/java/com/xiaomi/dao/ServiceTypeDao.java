package com.xiaomi.dao;

import com.xiaomi.model.ServiceType;

import java.util.List;
import java.util.Optional;

/** 服务类型数据访问接口，JDBC 实现见 ServiceTypeDaoImpl。 */
public interface ServiceTypeDao {

    List<ServiceType> findAll();

    Optional<ServiceType> findById(long id);
}
