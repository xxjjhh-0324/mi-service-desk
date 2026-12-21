package com.xiaomi.dao;

import com.xiaomi.model.Technician;
import com.xiaomi.model.TechnicianCandidate;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** 技师数据访问接口（派单用），JDBC 实现见 TechnicianDaoImpl。 */
public interface TechnicianDao {

    /** 门店里会做该服务（技能等级 ≥1）的在岗技师，带当前负载与该服务历史完成数。 */
    List<TechnicianCandidate> findCandidates(long storeId, long serviceTypeId);

    Optional<Technician> findById(long id);

    /** 按登录用户 id 找技师，用于「只能操作自己名下工单」的校验。 */
    Optional<Long> findIdByUserId(long userId);

    /** 事务内更新技师的最近派单时间（公平性因子用）。 */
    void touchLastAssigned(Connection connection, long technicianId, LocalDateTime at) throws SQLException;
}