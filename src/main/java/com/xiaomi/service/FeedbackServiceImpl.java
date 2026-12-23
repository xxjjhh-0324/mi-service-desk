package com.xiaomi.service;

import com.xiaomi.dao.FeedbackDao;
import com.xiaomi.dao.FeedbackDaoImpl;
import com.xiaomi.dao.WorkOrderDao;
import com.xiaomi.dao.WorkOrderDaoImpl;
import com.xiaomi.infra.Tx;
import com.xiaomi.model.CurrentUser;
import com.xiaomi.model.FeedbackView;
import com.xiaomi.model.Role;
import com.xiaomi.model.WorkOrder;
import com.xiaomi.model.WorkOrderStatus;

import javax.sql.DataSource;
import java.sql.SQLException;

/**
 * 评价（FR-C-06）：1–5 星 + 文字，一单一评，只有已关单的工单能评价。
 * 顾客只能评价自己的工单（BR-09）。
 */
public class FeedbackServiceImpl implements FeedbackService {

    private static final int COMMENT_MAX_LENGTH = 500;

    private final DataSource dataSource;
    private final FeedbackDao feedbackDao;
    private final WorkOrderDao workOrderDao;

    public FeedbackServiceImpl(DataSource dataSource) {
        this.dataSource = dataSource;
        this.feedbackDao = new FeedbackDaoImpl(dataSource);
        this.workOrderDao = new WorkOrderDaoImpl(dataSource);
    }

    public FeedbackView submit(CurrentUser user, long orderId, FeedbackCommand command) {
        if (user.role() != Role.CUSTOMER) {
            throw ApiException.forbidden("只有顾客可以评价");
        }
        WorkOrder order = workOrderDao.findById(orderId)
                .orElseThrow(() -> ApiException.notFound("工单不存在"));
        if (order.customerId() != user.id()) {
            throw ApiException.forbidden("只能评价自己的工单");
        }
        if (order.status() != WorkOrderStatus.CLOSED) {
            throw ApiException.conflict("工单关单后才能评价");
        }
        if (command == null || command.rating() == null) {
            throw ApiException.badRequest("rating 不能为空");
        }
        int rating = command.rating();
        if (rating < 1 || rating > 5) {
            throw ApiException.badRequest("rating 只能是 1 到 5");
        }
        String comment = normalizeComment(command.comment());
        if (feedbackDao.findByOrderId(orderId).isPresent()) {
            throw ApiException.conflict("该工单已评价");
        }
        try {
            Tx.run(dataSource, connection -> {
                feedbackDao.insert(connection, orderId, rating, comment);
                return null;
            });
        } catch (IllegalStateException e) {
            // 并发下同一工单撞了 order_id 唯一索引
            if (isDuplicateKey(e)) {
                throw ApiException.conflict("该工单已评价");
            }
            throw e;
        }
        return feedbackDao.findByOrderId(orderId)
                .orElseThrow(() -> new IllegalStateException("评价写入失败"));
    }

    public FeedbackView find(CurrentUser user, long orderId) {
        WorkOrder order = workOrderDao.findById(orderId)
                .orElseThrow(() -> ApiException.notFound("工单不存在"));
        if (user.role() == Role.CUSTOMER && order.customerId() != user.id()) {
            throw ApiException.forbidden("只能查看自己的工单");
        }
        return feedbackDao.findByOrderId(orderId).orElse(null);
    }

    private String normalizeComment(String comment) {
        if (comment == null) {
            return null;
        }
        String trimmed = comment.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > COMMENT_MAX_LENGTH) {
            throw ApiException.badRequest("评价内容不能超过 " + COMMENT_MAX_LENGTH + " 字");
        }
        return trimmed;
    }

    private boolean isDuplicateKey(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof SQLException sqlException && "23000".equals(sqlException.getSQLState())) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}
