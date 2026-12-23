package com.xiaomi.service;

import com.xiaomi.model.ServiceType;
import com.xiaomi.model.SlotView;
import com.xiaomi.model.StoreView;

import java.util.List;

/** 门店/服务/时段查询服务接口，实现见 CatalogServiceImpl。 */
public interface CatalogService {

    /** 某个门店某天的时段结果。 */
    record SlotsResult(long storeId, String storeName, String date, List<SlotView> slots) {
    }

    /** 门店列表，带备件是否可能缺件的提示（BR-07）。 */
    List<StoreView> stores();

    List<ServiceType> services();

    SlotsResult slots(long storeId, String dateText);
}
