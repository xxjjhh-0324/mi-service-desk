package com.xiaomi.service;

import com.xiaomi.model.CurrentUser;
import com.xiaomi.model.FeedbackView;

/** 评价服务接口（FR-C-06），实现见 FeedbackServiceImpl。 */
public interface FeedbackService {

    /** 提交评价：rating 1–5，comment 可选且不超过 500 字。 */
    record FeedbackCommand(Integer rating, String comment) {
    }

    /** 顾客给已关单的自己的工单评价，一单一评，重复评价 409。 */
    FeedbackView submit(CurrentUser user, long orderId, FeedbackCommand command);

    /** 工单的评价，员工或本单顾客可见；没有评价返回 null。 */
    FeedbackView find(CurrentUser user, long orderId);
}
