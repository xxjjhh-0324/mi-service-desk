-- mi-service-desk M4→M5 增量（BR-06 SLA / BR-07 备件）
-- 老库升级时执行一次；全新库直接 schema.sql + seed.sql 即可。
-- 本脚本可重复执行：sla_policy / part 走 ON DUPLICATE KEY UPDATE，part_stock 走 INSERT IGNORE。

USE mi_service_desk;
SET NAMES utf8mb4;

-- 1. SLA 策略（BR-06）：按服务类型 + 优先级；URGENT 取一半（至少 1 小时），等待备件默认暂停计时
INSERT INTO sla_policy (service_type_id, priority, hours, pause_on_waiting_parts)
SELECT st.id, p.priority,
       CASE p.priority
         WHEN 'URGENT' THEN GREATEST(1, st.sla_hours DIV 2)
         ELSE st.sla_hours
       END,
       1
FROM service_type st,
     (SELECT 'NORMAL' AS priority UNION ALL SELECT 'URGENT' UNION ALL SELECT 'REWORK') p
ON DUPLICATE KEY UPDATE hours = VALUES(hours), pause_on_waiting_parts = VALUES(pause_on_waiting_parts);

-- 2. 备件与门店库存（BR-07）
INSERT INTO part (id, sku, name, unit) VALUES
  (1, 'PART-SCREEN-A1', '屏幕总成', '块'),
  (2, 'PART-BATT-A1', '电池', '块'),
  (3, 'PART-MB-A1', '主板', '块'),
  (4, 'PART-FPC-A1', '尾插排线', '条'),
  (5, 'PART-CAM-A1', '摄像头模组', '个')
ON DUPLICATE KEY UPDATE sku = VALUES(sku), name = VALUES(name), unit = VALUES(unit);

INSERT IGNORE INTO part_stock (store_id, part_id, qty, reserved)
SELECT s.id, p.id, 10, 0
FROM store s
CROSS JOIN part p;