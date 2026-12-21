package com.xiaomi.dao;

import com.xiaomi.model.SlotRow;

import java.time.LocalDate;
import java.util.List;

/** 时段容量数据访问接口，JDBC 实现见 SlotDaoImpl。 */
public interface SlotDao {

    List<SlotRow> findByStoreAndDate(long storeId, LocalDate date);
}
