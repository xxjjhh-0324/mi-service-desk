package com.xiaomi.service;

import com.xiaomi.model.AppointmentView;
import com.xiaomi.model.CurrentUser;

import java.util.List;

/** 预约服务接口，实现见 AppointmentServiceImpl。 */
public interface AppointmentService {

    /** 创建预约的命令参数。 */
    record CreateCommand(long storeId, long serviceTypeId, String slotStart, String note) {
    }

    AppointmentView create(CurrentUser user, CreateCommand command, String idempotencyKey);

    List<AppointmentView> myAppointments(CurrentUser user);

    AppointmentView detail(CurrentUser user, long id);

    AppointmentView cancel(CurrentUser user, long id);

    AppointmentView reschedule(CurrentUser user, long id, String newSlotStart);
}
