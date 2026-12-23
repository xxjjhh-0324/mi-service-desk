-- mi-service-desk 演示种子数据（M1）
-- 用法：mysql -u root -p < seed.sql
-- 可重复执行。密码统一 demo123（PBKDF2-HMAC-SHA256，120000 次，每人独立盐）。
-- 时段按当天起算 7 天生成，隔天重跑会往后续期。

USE mi_service_desk;
SET NAMES utf8mb4;

-- 1. 演示账号
INSERT INTO `user` (username, password_hash, display_name, role, active) VALUES
  ('cust1', 'pbkdf2$120000$OaJE2Ky1UaT3Ghjh8dnMoQ==$fk6WoulzmCJy/28j+L2zFnIkwo30fR6Fe/rJ0Xe8x5g=', '王小明', 'CUSTOMER', 1),
  ('cust2', 'pbkdf2$120000$hvmT6HsCShMzXHiRlqO4Ug==$FryFZPzAJjwuiSZaTpIIi0DsSyPzjeOc9nY7bsZYWxI=', '李静', 'CUSTOMER', 1),
  ('front1', 'pbkdf2$120000$rgfKpkzKJqjIoPyUkZG9tg==$AwDn7QOyLjA8GcZOpViQRftK4zwx7FGzFjzXojlHXuM=', '前台小周', 'FRONT_DESK', 1),
  ('tech1', 'pbkdf2$120000$gBNJOOcppxa1fDVGEZOywA==$uM29mEzHOOFnLuKkdIP6ImUCSAcAQ06wuOVyTu3Lk/k=', '技师张伟', 'TECHNICIAN', 1),
  ('tech2', 'pbkdf2$120000$Rf7URbu/LWtWqfv5CaEczg==$FxJmqB5E+4JgszoRSATLBhoHlHTN+MblUQeCG5mhYJM=', '技师刘洋', 'TECHNICIAN', 1),
  ('tech3', 'pbkdf2$120000$7S23/C7MF+BURVQAcrnEzA==$ya/bs2JVMRaUN/SfiDr4vA1n28nM/iabxJhVJXcWaRI=', '技师陈晨', 'TECHNICIAN', 1),
  ('tech4', 'pbkdf2$120000$dPdQU6R4RLN6KuSw4xCWVw==$1RuHfJ/hy71Y1cP2jQBrvmK7jmPqSQ64Feybzh0H9NE=', '技师赵磊', 'TECHNICIAN', 1),
  ('tech5', 'pbkdf2$120000$ii5t9XgwdFIn06LV3xMZsg==$d/GhEyAa9KPv7UBF3XeBsvb+l45cDJm95Z99hsTOYoc=', '技师孙蕾', 'TECHNICIAN', 1),
  ('tech6', 'pbkdf2$120000$1bNct+0dky3gnxQRCY47Sw==$Ss9h2UzUa2KMsaCJW/L6MSoLDuhK6qRQDi5NlIqCEBo=', '技师周航', 'TECHNICIAN', 1),
  ('tech7', 'pbkdf2$120000$qCgSSH1ft16+H/YvfkgxxA==$xhTCiWgvDmt3eigEKUtLqFm24+6EGLoM56V1cCWhXzs=', '技师吴倩', 'TECHNICIAN', 1),
  ('tech8', 'pbkdf2$120000$EucjbMTQZHfaUfglGrYntw==$MV85b/AYLu67WOcwq0bHAp6ptaQiBGVidCNGgSmw1mw=', '技师郑凯', 'TECHNICIAN', 1),
  ('manager1', 'pbkdf2$120000$eCC4wzcMBWAELCHfjLetIQ==$uFuUMvE38yll9dygqVi/ElrLm1MflvcyazzHdeIaSDQ=', '店长马俊', 'MANAGER', 1),
  ('admin', 'pbkdf2$120000$zcEpzc7SAu4/PP1vaO4PCA==$W0TlJJljYz4qYR+TuSDa5Tk5ph+F6mKkJp3Mn2Cb5RE=', '系统管理员', 'ADMIN', 1)
ON DUPLICATE KEY UPDATE
  password_hash = VALUES(password_hash),
  display_name = VALUES(display_name),
  role = VALUES(role),
  active = VALUES(active);

-- 2. 门店
INSERT INTO store (id, name, address, open_time, close_time, slot_minutes, active) VALUES
  (1, '河西店', '长沙市岳麓区枫林三路 1 号', '09:00:00', '18:00:00', 30, 1),
  (2, '城南店', '长沙市天心区芙蓉南路 88 号', '09:00:00', '18:00:00', 30, 1),
  (3, '星沙店', '长沙市长沙县星沙大道 66 号', '09:00:00', '18:00:00', 30, 1)
ON DUPLICATE KEY UPDATE
  address = VALUES(address),
  open_time = VALUES(open_time),
  close_time = VALUES(close_time),
  slot_minutes = VALUES(slot_minutes),
  active = VALUES(active);

-- 3. 服务类型
INSERT INTO service_type (id, name, duration_min, sla_hours, active) VALUES
  (1, '屏幕更换', 60, 2, 1),
  (2, '电池更换', 45, 2, 1),
  (3, '系统与软件', 30, 1, 1),
  (4, '主板维修', 180, 24, 1),
  (5, '进水处理', 120, 48, 1)
ON DUPLICATE KEY UPDATE
  name = VALUES(name),
  duration_min = VALUES(duration_min),
  sla_hours = VALUES(sla_hours),
  active = VALUES(active);

-- 4. 技师：tech1–3 河西店，tech4–6 城南店，tech7–8 星沙店
INSERT INTO technician (user_id, store_id, display_name, active, max_load)
SELECT u.id, x.store_id, u.display_name, 1, 5
FROM (
  SELECT 'tech1' AS username, 1 AS store_id
  UNION ALL SELECT 'tech2', 1
  UNION ALL SELECT 'tech3', 1
  UNION ALL SELECT 'tech4', 2
  UNION ALL SELECT 'tech5', 2
  UNION ALL SELECT 'tech6', 2
  UNION ALL SELECT 'tech7', 3
  UNION ALL SELECT 'tech8', 3
) x
JOIN `user` u ON u.username = x.username
ON DUPLICATE KEY UPDATE
  store_id = VALUES(store_id),
  display_name = VALUES(display_name),
  active = 1;

-- 5. 技师技能：8 名技师都会 5 项服务，等级 1–3 轮转
INSERT IGNORE INTO technician_skill (technician_id, service_type_id, level)
SELECT t.id, st.id, 1 + MOD(t.id + st.id, 3)
FROM technician t
CROSS JOIN service_type st;

-- 6. 时段：今天起 7 天，09:00–18:00 每 30 分钟一个，周日不排，容量 4（规格 BR-01 默认值）
INSERT IGNORE INTO store_slot (store_id, slot_start, capacity, booked)
WITH RECURSIVE days AS (
  SELECT 0 AS n
  UNION ALL
  SELECT n + 1 FROM days WHERE n < 6
), slot_index AS (
  SELECT 0 AS k
  UNION ALL
  SELECT k + 1 FROM slot_index WHERE k < 17
)
SELECT s.id,
       TIMESTAMPADD(MINUTE, k.k * 30, TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL d.n DAY), '09:00:00')),
       4,
       0
FROM store s
CROSS JOIN days d
CROSS JOIN slot_index k
WHERE DAYOFWEEK(DATE_ADD(CURDATE(), INTERVAL d.n DAY)) <> 1;

-- 早期按容量 3 生成过的库，一并纠正到 4
UPDATE store_slot SET capacity = 4 WHERE capacity <> 4 AND booked <= 4;

-- 7. 系统设置：派单评分权重（BR-04）与排队 aging 上限（BR-05）
INSERT INTO settings (setting_key, setting_value) VALUES
  ('dispatch.weight.skill', '0.35'),
  ('dispatch.weight.load', '0.25'),
  ('dispatch.weight.fairness', '0.15'),
  ('dispatch.weight.sla', '0.15'),
  ('dispatch.weight.parts', '0.10'),
  ('queue.aging.cap', '2')
ON DUPLICATE KEY UPDATE setting_value = VALUES(setting_value);

-- 8. SLA 策略（BR-06）：按服务类型 + 优先级，小时数按营业时间累加；等待备件默认暂停计时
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

-- 9. 备件与门店库存（BR-07）：5 种备件，每店各备 10 个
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