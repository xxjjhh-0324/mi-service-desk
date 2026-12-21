package com.xiaomi.dao;

import com.xiaomi.model.OrderPartView;
import com.xiaomi.model.PartStockView;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

/** 备件数据访问接口（BR-07），JDBC 实现见 PartDaoImpl。 */
public interface PartDao {

    /** 备件 + 门店库存快照；备件不存在返回空，没有库存行时 qty/reserved 记 0。 */
    Optional<PartStockView> findStock(long storeId, long partId);

    /** 门店全部备件库存（没有库存行的备件记 0），按备件 id 升序。 */
    List<PartStockView> listStock(long storeId);

    /** 事务内预留：available = qty - reserved 不够返回 false。 */
    boolean reserve(Connection connection, long storeId, long partId, int qty) throws SQLException;

    /** 事务内消耗：预留与库存都不够返回 false。 */
    boolean consume(Connection connection, long storeId, long partId, int qty) throws SQLException;

    /** 事务内释放预留：预留不够返回 false。 */
    boolean release(Connection connection, long storeId, long partId, int qty) throws SQLException;

    /** 事务内写一条 order_part 记录，返回自增主键。 */
    long insertOrderPart(Connection connection, long orderId, long partId, int qty, String status) throws SQLException;

    /** 工单的备件记录，按时间正序。 */
    List<OrderPartView> listOrderParts(long orderId);
}