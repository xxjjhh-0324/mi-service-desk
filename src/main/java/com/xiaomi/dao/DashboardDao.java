package com.xiaomi.dao;

import com.xiaomi.model.DashboardOrderRow;
import com.xiaomi.model.Technician;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 指标看板的数据访问接口（FR-M-06），JDBC 实现见 DashboardDaoImpl。 */
public interface DashboardDao {

    /** created_at 落在 [from, to) 内的工单。 */
    List<DashboardOrderRow> findOrdersCreatedBetween(LocalDateTime from, LocalDateTime to);

    /** 在岗技师（active = 1）。 */
    List<Technician> findActiveTechnicians();

    /** created_at 落在 [from, to) 内，各技师承接的工单数（未派单的工单不计入）。 */
    Map<Long, Integer> countOrdersByTechnician(LocalDateTime from, LocalDateTime to);
}
