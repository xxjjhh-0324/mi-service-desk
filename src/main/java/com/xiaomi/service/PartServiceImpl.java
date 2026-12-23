package com.xiaomi.service;

import com.xiaomi.dao.PartDao;
import com.xiaomi.dao.PartDaoImpl;
import com.xiaomi.dao.TechnicianDao;
import com.xiaomi.dao.TechnicianDaoImpl;
import com.xiaomi.dao.WorkOrderDao;
import com.xiaomi.dao.WorkOrderDaoImpl;
import com.xiaomi.infra.Times;
import com.xiaomi.infra.Tx;
import com.xiaomi.model.CurrentUser;
import com.xiaomi.model.OrderPartView;
import com.xiaomi.model.PartStockView;
import com.xiaomi.model.Role;
import com.xiaomi.model.WorkOrder;

import javax.sql.DataSource;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 备件预留 / 消耗 / 释放（BR-07、FR-T-03）：
 * 库存变更全部条件更新，qty/reserved 不会为负；每次操作写一条 order_part 与 PART 事件。
 * 技师只能操作自己名下的工单，店长/管理员不限（BR-09）。
 */
public class PartServiceImpl implements PartService {

    private static final Set<Role> PART_ROLES = Set.of(Role.TECHNICIAN, Role.MANAGER, Role.ADMIN);
    private static final int NOTE_MAX_LENGTH = 500;

    private final DataSource dataSource;
    private final WorkOrderDao workOrderDao;
    private final PartDao partDao;
    private final TechnicianDao technicianDao;

    public PartServiceImpl(DataSource dataSource) {
        this.dataSource = dataSource;
        this.workOrderDao = new WorkOrderDaoImpl(dataSource);
        this.partDao = new PartDaoImpl(dataSource);
        this.technicianDao = new TechnicianDaoImpl(dataSource);
    }

    public List<OrderPartView> operate(CurrentUser user, long orderId, PartCommand command) {
        if (!PART_ROLES.contains(user.role())) {
            throw ApiException.forbidden("只有技师、店长或管理员可以操作备件");
        }
        WorkOrder order = workOrderDao.findById(orderId)
                .orElseThrow(() -> ApiException.notFound("工单不存在"));
        if (user.role() == Role.TECHNICIAN) {
            long technicianId = technicianIdOf(user.id());
            if (order.technicianId() == null || order.technicianId() != technicianId) {
                throw ApiException.forbidden("只能操作自己名下的工单");
            }
        }
        if (order.status().terminal()) {
            throw ApiException.conflict("工单已结束，不能操作备件");
        }
        if (command == null || command.partId() == null) {
            throw ApiException.badRequest("partId 不能为空");
        }
        if (command.qty() == null || command.qty() <= 0) {
            throw ApiException.badRequest("qty 必须大于 0");
        }
        String action = command.action() == null ? "" : command.action().trim().toUpperCase(Locale.ROOT);
        if (!Set.of("RESERVE", "CONSUME", "RELEASE").contains(action)) {
            throw ApiException.badRequest("action 只能是 RESERVE、CONSUME 或 RELEASE");
        }

        PartStockView stock = partDao.findStock(order.storeId(), command.partId())
                .orElseThrow(() -> ApiException.notFound("备件不存在"));
        int qty = command.qty();
        String note = normalizeNote(command.note());
        String eventNote = switch (action) {
            case "RESERVE" -> "预留备件：" + stock.name() + " ×" + qty;
            case "CONSUME" -> "消耗备件：" + stock.name() + " ×" + qty;
            default -> "释放备件：" + stock.name() + " ×" + qty;
        };
        String finalNote = note == null ? eventNote : eventNote + "（" + note + "）";

        Tx.run(dataSource, connection -> {
            boolean ok = switch (action) {
                case "RESERVE" -> partDao.reserve(connection, order.storeId(), stock.partId(), qty);
                case "CONSUME" -> partDao.consume(connection, order.storeId(), stock.partId(), qty);
                default -> partDao.release(connection, order.storeId(), stock.partId(), qty);
            };
            if (!ok) {
                throw switch (action) {
                    case "RESERVE" -> ApiException.conflict("备件库存不足（可用 " + stock.available() + "）");
                    case "CONSUME" -> ApiException.conflict("预留不足，无法消耗");
                    default -> ApiException.conflict("预留不足，无法释放");
                };
            }
            partDao.insertOrderPart(connection, orderId, stock.partId(), qty,
                    switch (action) {
                        case "RESERVE" -> "RESERVED";
                        case "CONSUME" -> "CONSUMED";
                        default -> "RELEASED";
                    });
            workOrderDao.insertEvent(connection, orderId, "PART", order.status().name(), order.status().name(),
                    user.id(), finalNote);
            return null;
        });
        return partDao.listOrderParts(orderId);
    }

    private long technicianIdOf(long userId) {
        return technicianDao.findIdByUserId(userId)
                .orElseThrow(() -> ApiException.forbidden("只能操作自己名下的工单"));
    }

    public List<PartStockView> listStock(CurrentUser user, long storeId) {
        if (!PART_ROLES.contains(user.role())) {
            throw ApiException.forbidden("只有技师、店长或管理员可以查看备件库存");
        }
        if (user.role() == Role.TECHNICIAN) {
            long technicianId = technicianIdOf(user.id());
            long ownStoreId = technicianDao.findById(technicianId)
                    .orElseThrow(() -> ApiException.forbidden("技师档案不存在"))
                    .storeId();
            if (ownStoreId != storeId) {
                throw ApiException.forbidden("只能查看本店的备件库存");
            }
        }
        return partDao.listStock(storeId);
    }

    public List<OrderPartView> listOrderParts(CurrentUser user, long orderId) {
        WorkOrder order = workOrderDao.findById(orderId)
                .orElseThrow(() -> ApiException.notFound("工单不存在"));
        if (user.role() == Role.CUSTOMER && order.customerId() != user.id()) {
            throw ApiException.forbidden("只能查看自己的工单");
        }
        return partDao.listOrderParts(orderId);
    }

    private String normalizeNote(String note) {
        if (note == null) {
            return null;
        }
        String trimmed = note.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > NOTE_MAX_LENGTH) {
            throw ApiException.badRequest("备注不能超过 " + NOTE_MAX_LENGTH + " 字");
        }
        return trimmed;
    }
}