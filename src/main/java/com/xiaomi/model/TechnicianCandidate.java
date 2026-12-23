package com.xiaomi.model;

import java.time.LocalDateTime;

/**
 * 派单候选技师的评分输入：档案、当前负载、技能等级、该服务历史完成数、上次派单时间。
 */
public record TechnicianCandidate(long technicianId, String displayName, int maxLoad, int activeLoad,
                                  int skillLevel, int completedCount, LocalDateTime lastAssignedAt) {
}