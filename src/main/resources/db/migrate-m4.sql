-- M3 → M4 增量脚本（已有库执行一次即可；新建库直接跑 schema.sql 已含该列）
-- M4 给 work_order 增 service_type_id：预约签到建单时写入预约的服务类型，
-- walk-in 建单（无预约）直接写入前台选择的服务类型，派单评分按它匹配技师技能。
USE mi_service_desk;
SET NAMES utf8mb4;

ALTER TABLE work_order ADD COLUMN service_type_id BIGINT NULL AFTER customer_id;

UPDATE work_order w
JOIN appointment a ON a.id = w.appointment_id
SET w.service_type_id = a.service_type_id
WHERE w.service_type_id IS NULL;