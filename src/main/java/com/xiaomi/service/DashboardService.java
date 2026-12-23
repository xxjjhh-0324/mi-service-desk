package com.xiaomi.service;

import com.xiaomi.model.CurrentUser;
import com.xiaomi.model.DashboardSummary;

import java.time.LocalDate;

/** 指标看板服务接口（FR-M-06），实现见 DashboardServiceImpl。 */
public interface DashboardService {

    /** 指定日期的指标汇总；date 为空时取今天（Asia/Shanghai）。 */
    DashboardSummary summary(CurrentUser user, LocalDate date);
}
