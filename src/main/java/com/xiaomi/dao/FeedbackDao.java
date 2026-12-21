package com.xiaomi.dao;

import com.xiaomi.model.FeedbackView;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Optional;

/** 评价数据访问接口（FR-C-06），JDBC 实现见 FeedbackDaoImpl。 */
public interface FeedbackDao {

    /** 工单的评价，一单一评（order_id 唯一），没有返回空。 */
    Optional<FeedbackView> findByOrderId(long orderId);

    /** 事务内写一条评价，返回自增主键。 */
    long insert(Connection connection, long orderId, int rating, String comment) throws SQLException;
}
