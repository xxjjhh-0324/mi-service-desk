package com.xiaomi.dao;

import com.xiaomi.model.SlaPolicy;

import java.util.Optional;

/** sla_policy 表只读（BR-06），JDBC 实现见 SlaPolicyDaoImpl。 */
public interface SlaPolicyDao {

    /** 服务类型 + 优先级对应的 SLA 策略，没有配置行时为空（调用方回退 service_type.sla_hours）。 */
    Optional<SlaPolicy> find(long serviceTypeId, String priority);
}