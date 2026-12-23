# API 快照 · M8（2026-12-16）

基址：`http://localhost:8888/mi-service-desk`

统一响应：`{"code":0,"message":"ok","data":...}`。错误码见需求规格 7.3。
除 `/health` 和 `/auth/login` 外，所有接口都需要登录会话（Cookie `JSESSIONID`，`HttpOnly`）。

**M2 起所有写操作（POST/PUT/DELETE）必须带 `X-CSRF-Token` 头**，值从登录响应或 `/me` 的 `csrfToken` 取。缺失或不匹配返回 `403`，`code: 1003`。

## GET /api/v1/health

公开。

```json
{"code":0,"message":"ok","data":{"db":"ok","job":"2026-12-15T14:05:46.9390818+08:00","version":"1.0-SNAPSHOT"}}
```

数据库不可用时响应 `503`：`{"code":503,"message":"db unavailable","data":{"db":"fail",...}}`。

## POST /api/v1/auth/login

公开。请求体：

```json
{"username":"front1","password":"demo123"}
```

成功 `200`，同时下发会话 Cookie：

```json
{"code":0,"message":"ok","data":{"user":{"id":3,"username":"front1","displayName":"前台小周","role":"FRONT_DESK"},"csrfToken":"1f8b0d1c7e5a4f2b9c3d6e8a0b1c2d3e"}}
```

用户名或密码错误 `401`：

```json
{"code":1002,"message":"用户名或密码错误","data":null}
```

用户名或密码为空 `400`，`code: 1001`。

## POST /api/v1/auth/logout

需登录。销毁会话，返回 `{"code":0,"message":"ok","data":null}`。

## GET /api/v1/me

需登录。结构与登录一致，`data` 为 `{user, csrfToken}`：

```json
{"code":0,"message":"ok","data":{"user":{"id":3,"username":"front1","displayName":"前台小周","role":"FRONT_DESK"},"csrfToken":"1f8b0d1c7e5a4f2b9c3d6e8a0b1c2d3e"}}
```

未登录 `401`：`{"code":1002,"message":"未登录或会话已过期","data":null}`。

## GET /api/v1/stores

需登录。

```json
{"code":0,"message":"ok","data":[{"id":1,"name":"河西店","address":"长沙市岳麓区枫林三路 1 号","openTime":"09:00","closeTime":"18:00","slotMinutes":30}]}
```

## GET /api/v1/services

需登录。

```json
{"code":0,"message":"ok","data":[{"id":1,"name":"屏幕更换","durationMin":60,"slaHours":2}]}
```

## GET /api/v1/stores/{id}/slots?date=yyyy-MM-dd

需登录。日期窗口为今天起 7 天（含今天）。

```json
{
  "code": 0,
  "message": "ok",
  "data": {
    "storeId": 1,
    "storeName": "河西店",
    "date": "2026-12-16",
    "slots": [
      {"slotStart":"2026-12-16T09:00:00+08:00","capacity":4,"booked":0,"remaining":4,"available":true}
    ]
  }
}
```

- `available` 为 `false` 表示已满或时间已过。
- 周日不排时段，返回空数组。
- 日期格式错或超出窗口：`400`，`code: 1001`。
- 门店不存在：`404`，`code: 1004`。
- 路径不对（如 `/stores/1/foo`）：`404`，`code: 1004`。

## POST /api/v1/appointments

需登录，仅 `CUSTOMER` 角色可自助创建（员工走前台代客流程，见后续里程碑）。

请求头：`Content-Type: application/json`、`X-CSRF-Token: <token>`，可选 `Idempotency-Key: <唯一串>`。

请求体（`slotStart` 可写裸时间或带偏移，都按 `Asia/Shanghai` 解释）：

```json
{"storeId":1,"serviceTypeId":3,"slotStart":"2026-12-16T10:00","note":"屏幕偶尔闪"}
```

成功 `200`：

```json
{
  "code": 0,
  "message": "ok",
  "data": {
    "id": 1,
    "userId": 1,
    "storeId": 1,
    "storeName": "河西店",
    "serviceTypeId": 3,
    "serviceName": "系统与软件",
    "slotStart": "2026-12-16T10:00:00+08:00",
    "slotEnd": "2026-12-16T10:30:00+08:00",
    "durationMin": 30,
    "status": "BOOKED",
    "note": "屏幕偶尔闪",
    "createdAt": "2026-12-15T21:10:04+08:00"
  }
}
```

`slotEnd` = `slotStart` + 服务时长，服务时长占几个 30 分钟格就锁几个格，全部条件更新成功才提交。

失败分支：

| 场景 | HTTP | code | message |
| --- | --- | --- | --- |
| 缺 `storeId/serviceTypeId/slotStart` | 400 | 1001 | storeId、serviceTypeId、slotStart 都不能为空 |
| 不在整 30 分钟 | 400 | 1001 | 预约时间必须落在整 30 分钟 |
| 过去时间或超出 7 天 | 400 | 1001 | 日期超出可预约窗口（今天起 7 天） |
| 跨营业结束时间 | 400 | 1001 | 该时段超出营业时间 |
| 门店 / 服务类型不存在 | 404 | 1004 | 门店不存在 / 服务类型不存在 |
| 同店同时段有有效预约 | 409 | 1005 | 你在该门店这个时段已有预约 |
| 任一时段已满 | 409 | 1005 | 时段已满 |
| 员工调用 | 403 | 1003 | 只有顾客可以自助预约 |
| 缺或错的 CSRF | 403 | 1003 | CSRF 校验失败 |

同一个 `Idempotency-Key` 重复提交只会生成一单，后续请求返回同一单的 `200`。

## GET /api/v1/appointments

需登录。`CUSTOMER` 返回自己的预约，`FRONT_DESK`/`MANAGER`/`ADMIN` 返回全部门店的预约。按 `slotStart` 倒序，返回数组，元素结构同上。

## GET /api/v1/appointments/{id}

需登录。`CUSTOMER` 只能看自己的单，越权 `403`，`code: 1003`；不存在 `404`，`code: 1004`。

## POST /api/v1/appointments/{id}/cancel

需登录，需 CSRF。

- 顾客：只能取消自己的单，且必须在开始前 2 小时之外，否则 `409`「已过取消截止时间（开始前 2 小时）」。
- 前台/店长/管理员：不受 2 小时限制，可代客取消。
- 时段已开始或已过：`409`。
- 状态不是 `BOOKED`：`409`。

成功返回该单最新结构，`status` 变为 `CANCELLED`，对应时段 `booked - 1`（不小于 0）。

## POST /api/v1/appointments/{id}/reschedule

需登录，需 CSRF。请求体只传新时间：

```json
{"slotStart":"2026-12-16T14:00"}
```

逻辑为「先锁新时段，再释放旧时段」，新时段任一格满了就整体回滚，旧预约保持原样。2 小时截止规则与取消一致。成功返回更新后的单结构（同一 `id`，新 `slotStart/slotEnd`）。

## POST /api/v1/appointments/{id}/check-in

需登录，需 CSRF，前台/店长/管理员可用。签到并建单：预约 `BOOKED` → `CHECKED_IN`，同时建工单（状态 `CREATED`），并写第一条时间线事件。返回工单结构：

```json
{
  "id": 1,
  "orderNo": "WO-2612-0001",
  "appointmentId": 1,
  "storeId": 1,
  "storeName": "河西店",
  "customerId": 1,
  "customerName": "王小明",
  "technicianId": null,
  "technicianName": null,
  "status": "CREATED",
  "priority": "NORMAL",
  "startedAt": null,
  "finishedAt": null,
  "createdAt": "2026-12-15T16:34:58+08:00",
  "updatedAt": "2026-12-15T16:34:58+08:00"
}
```

- `orderNo` 格式 `WO-yyMM-四位序号`，由 id 与创建时间推算，不单独存列。
- 预约已签到：`409`，`该预约已签到`；状态不是 `BOOKED`：`409`，`当前状态不可签到`。
- 顾客调用：`403`，`只有前台可以签到`。

## GET /api/v1/orders

需登录，员工（技师/前台/店长/管理员）可见，顾客 `403`「只有员工可以查看工单池」。查询参数：`status`（可选，非法值 400）、`limit`（默认 50，最大 200）、`offset`（默认 0）。返回工单结构数组，按创建时间倒序。

M6-F 在工单结构末尾新增三个 SLA 字段（`WorkOrderView`），供看板展示倒计时：`slaDueAt`（截止时间，可能为 `null`）、`slaPausedMinutes`（等待备件累计暂停分钟）、`slaHours`（该单 SLA 时限小时数，可能为 `null`）。工单结构示例：

```json
{
  "id": 7, "orderNo": "WO-2612-0007", "appointmentId": null,
  "storeId": 1, "storeName": "河西店",
  "serviceTypeId": 5, "serviceName": "进水处理",
  "customerId": 1, "customerName": "王小明",
  "technicianId": 3, "technicianName": "技师陈晨",
  "status": "ASSIGNED", "priority": "URGENT",
  "startedAt": null, "finishedAt": null,
  "createdAt": "2026-12-16T11:38:57+08:00", "updatedAt": "2026-12-16T11:39:13+08:00",
  "slaDueAt": "2026-12-18T17:39:00+08:00", "slaPausedMinutes": 0, "slaHours": 24
}
```


## GET /api/v1/orders/{id}

需登录。员工都能看；顾客只能看自己的单，越权 `403`「只能查看自己的工单」。

## GET /api/v1/orders/{id}/timeline

需登录，可见范围同详情。返回事件数组，按时间正序：

```json
[{"id":1,"orderId":1,"eventType":"STATUS","fromStatus":null,"toStatus":"CREATED",
  "actorId":3,"actorName":"前台小周","note":"预约签到，建工单","createdAt":"2026-12-15T16:34:58+08:00"}]
```

## POST /api/v1/orders/{id}/status

需登录，需 CSRF。请求体：`{"toStatus":"ASSIGNED","note":"可选备注"}`。

权限：顾客 `403`「顾客不能操作工单」；技师只能操作本店的单，越权 `403`「只能操作本店的工单」；前台/店长/管理员不限。

状态机（需求规格 3.3，取消只允许在 `CREATED`/`ASSIGNED` 阶段）：

| 当前 | 允许到 |
| --- | --- |
| `CREATED` | `ASSIGNED`、`CANCELLED` |
| `ASSIGNED` | `DIAGNOSING`、`CANCELLED` |
| `DIAGNOSING` | `REPAIRING`、`WAITING_PARTS` |
| `WAITING_PARTS` | `REPAIRING` |
| `REPAIRING` | `COMPLETED` |
| `COMPLETED` | `PICKED_UP` |
| `PICKED_UP` | `CLOSED` |
| `CLOSED` / `CANCELLED` | 无（终态） |

- 非法流转 `409`，如 `非法状态流转：CREATED 不能到 DIAGNOSING`。
- 取消只在 `CREATED`/`ASSIGNED` 可用，且 `note` 必填（`400`「取消需要填写原因」）；进入诊断后再取消 `409`「已进入诊断，不能取消」。
- 进入 `DIAGNOSING` 记 `startedAt`，进入 `COMPLETED` 记 `finishedAt`。
- 流转到 `CLOSED` 时把关联预约置为 `CLOSED`。
- 每次流转写一条 `work_order_event`（from、to、actor、note）。

## POST /api/v1/orders（M4 · walk-in 建单，FR-F-02）

需登录，需 CSRF，前台/店长/管理员可用（顾客 `403`「只有前台可以 walk-in 建单」）。到店顾客没有预约时直接建单：

```json
{"storeId":1,"customerId":2,"serviceTypeId":2,"priority":"URGENT","note":"顾客到店描述"}
```

- `priority` 可省略（默认 `NORMAL`），只能是 `NORMAL`/`URGENT`/`REWORK`。
- 缺 `storeId`/`customerId`/`serviceTypeId`：`400`「storeId、customerId、serviceTypeId 都不能为空」。
- 门店/服务类型/顾客不存在：`404`；所选账号不是顾客：`400`「所选账号不是顾客」。
- 成功返回工单结构（`appointmentId` 为 `null`，`status` 为 `CREATED`），并写时间线事件「walk-in 建单：…」。

## GET /api/v1/orders/{id}/dispatch-suggestion（M4 · 派单建议，FR-M-02）

需登录，仅店长/管理员（其余 `403`「只有店长或管理员可以派单」）。工单不存在 `404`；状态不是 `CREATED`/`ASSIGNED` `409`「当前状态不可派单：…」。

```json
{
  "orderId": 4, "orderNo": "WO-2612-0004", "status": "CREATED",
  "serviceTypeId": 2, "serviceName": "电池更换", "priority": "URGENT",
  "weights": {"skill":0.35,"load":0.25,"fairness":0.15,"sla":0.15,"parts":0.1},
  "suggested": {"technicianId":3,"displayName":"技师陈晨","score":0.815,
    "factors":{"skill":0.6,"load":1.0,"fairness":1.0,"sla":0.7,"parts":1.0},
    "reasons":["当前负载：进行中 0/5 单","技能匹配：电池更换 3 级，历史完成 0 单","公平性：尚未派过单"]},
  "candidates": [ ... 前 3 名，结构同 suggested ... ],
  "queue": [{"orderId":4,"orderNo":"WO-2612-0004","priority":"URGENT","score":2,
    "waitingMinutes":0,"position":1,"promisedAt":null,"createdAt":"..."}],
  "message": "建议派给 技师陈晨（评分 0.815），可在下方手动改派"
}
```

- 评分（BR-04）：技能 0.35、负载 0.25、公平 0.15、SLA 0.15、备件 0.10，各因子 0–1 归一后加权；权重在 `settings` 表 `dispatch.weight.*` 可调，解析失败回退默认。同分按技师工号升序。
- 硬过滤：进行中工单数已达 `max_load` 的技师不进候选；无候选时 `suggested` 为 `null`、`message`「暂无可用技师，工单进入队列排队」。
- 排队（BR-05）：`queue` 为本店全部 `CREATED` 工单排位；有效分 = 优先级（REWORK 3 / URGENT 2 / NORMAL 1）+ min(aging 上限, 等待分钟/30)，aging 上限在 `settings` 表 `queue.aging.cap`（默认 2）；同分按承诺时间升序（空的排最后）→ 创建时间 → 工单号。

## POST /api/v1/orders/{id}/assign（M4 · 派单/改派，FR-M-03）

需登录，需 CSRF，仅店长/管理员。请求体：

```json
{"technicianId": 3, "reason": "顾客指定陈晨"}
```

- `technicianId` 为空 → 自动派单（取评分第一名），无需 reason；无候选 `409`「暂无可用技师，工单进入队列排队」。
- 手动派单 `reason` 必填（`400`「手动派单需要填写原因」）；技师不存在 `404`「技师不存在」；不在本门店或未启用 `400`「所选技师不在本门店或未启用」；派给当前已派的同一技师 `409`「工单已派给这位技师」。
- 状态不是 `CREATED`/`ASSIGNED`：`409`「当前状态不可派单：…」。
- 成功：写 `technician_id`，`CREATED` → `ASSIGNED`（已派的改派保持 `ASSIGNED`），写一条 `ASSIGN` 事件（note 记「自动派单：评分 x；…」或「手动派单：原因」，改派前缀「改派（自动/手动）」），并更新技师 `last_assigned_at`。返回更新后的工单结构。

## POST /api/v1/orders/{id}/parts（M5 · 备件预留/消耗/释放，BR-07）

需登录，需 CSRF，技师/店长/管理员可用（技师只能操作自己名下的单，越权 `403`「只能操作自己名下的工单」）。请求体：

```json
{"action": "RESERVE", "partId": 2, "qty": 3, "note": "换电池"}
```

- `action` 三选一：`RESERVE` 预留（`reserved += qty`）、`CONSUME` 消耗（`reserved -= qty, qty -= qty`）、`RELEASE` 释放预留（`reserved -= qty`）。
- `qty` 必须 > 0；`action` 非法 `400`「action 只能是 RESERVE、CONSUME 或 RELEASE」。
- 库存不足 `409`「备件库存不足（可用 N）」；消耗/释放时预留不够 `409`「预留不足，无法消耗/释放」。
- 库存变更全部条件更新，`qty`/`reserved` 永不为负；每次操作写一条 `order_part`（RESERVED/CONSUMED/RELEASED）与一条 `PART 事件。
- 成功返回该工单全部备件记录：

```json
[{"id":1,"orderId":6,"partId":2,"sku":"PART-BATT-A1","name":"电池","qty":3,"status":"RESERVED","createdAt":"2026-12-16T10:54:10+08:00"}]
```

## GET /api/v1/admin/parts?storeId=（M6-H · 门店备件库存，FR-M-07 / FR-T-03）

需登录。技师、店长、管理员可用；技师只能查本店，越权 `403`「只能查看本店的备件库存」；`storeId` 缺失或不合法 `400`。

```json
[{"partId":1,"sku":"PART-SCREEN-A1","name":"屏幕总成","qty":10,"reserved":0}]
```

可用量 = `qty - reserved`；没有库存行的备件按 0 返回。

## GET /api/v1/orders/{id}/parts（M6-H · 工单备件记录）

需登录。员工或本单顾客可见，顾客查他单 `403`「只能查看自己的工单」。

```json
[{"id":1,"orderId":6,"partId":2,"sku":"PART-BATT-A1","name":"电池","qty":3,"status":"RESERVED","createdAt":"2026-12-16T10:54:10+08:00"}]
```

## GET /api/v1/dashboard/summary?date=yyyy-MM-dd（M6-I · 指标看板，FR-M-06 / 8.3）

需登录，店长与管理员可用，其他角色 `403`「只有店长或管理员可以查看指标看板」。`date` 省略取今天（Asia/Shanghai），格式错误 `400`。

口径：

- 当日工单 = `created_at` 落在 `[date 00:00, 次日 00:00)`。
- 等待 = `started_at - created_at`（分钟），只统计已开始处理的工单；返回样本数、平均、P95。
- SLA：`sla_due_at` 非空且未取消的工单里，`met` 按时完成、`breached` 已超时（含未完成但已过截止）、`pending` 未到期；`rate` = met ÷（met + breached），无分母为 `null`；`avgOvertimeMinutes` 为已超时工单的平均超出分钟数。
- 利用率：各在岗技师当日营业时段（09:00–18:00）内工单占用时长 ÷（在岗技师数 × 540 分钟），未开始记 0，进行中算到当前时间。
- 缺件率：当日工单中出现过 `WAITING_PARTS` 的比例。
- Gini：`date` 所在自然周（周一至周日）各在岗技师承接工单数的基尼系数（BR-12，目标 ≤0.25）。
- 所有 `rate` 为百分比（0–100，保留一位小数）。

```json
{"date":"2026-12-16","orderCount":4,
 "waiting":{"sampleCount":2,"avgMinutes":47.0,"p95Minutes":89.0},
 "sla":{"met":0,"breached":2,"pending":1,"rate":0.0,"avgOvertimeMinutes":340.5},
 "utilization":{"activeTechnicians":8,"busyMinutes":725,"capacityMinutes":4320,"rate":16.8,
   "technicians":[{"technicianId":1,"displayName":"技师张伟","orderCount":1,"busyMinutes":382}]},
 "shortageCount":1,"shortageRate":25.0,
 "gini":{"weekStart":"2026-12-14","weekEnd":"2026-12-20","value":0.688,
   "loads":[{"technicianId":1,"displayName":"技师张伟","orderCount":1,"busyMinutes":0}]}}
```

## GET /api/v1/orders/mine（M6-J · 顾客自己的工单，FR-C-05）

需登录，只对 `CUSTOMER` 开放，其他角色 `403`「只有顾客可以查看自己的工单列表」。按创建时间倒序返回 `WorkOrderView` 数组（字段同 `GET /orders/{id}`）。前端用 `slaDueAt` 作为预计完成时间，`status`/`technicianName`/`slaHours` 用于展示状态与 SLA 三档。

## GET /api/v1/orders/{id}/feedback（M6-K · 查看评价）

需登录，员工或本单顾客可见（顾客查他单 `403`）。没有评价时 `data` 为 `null`：

```json
{"id":1,"orderId":1,"rating":5,"comment":"师傅很专业，换屏很快。","createdAt":"2026-12-16T17:33:44+08:00"}
```

## POST /api/v1/orders/{id}/feedback（M6-K · 提交评价，FR-C-06）

需登录、需 CSRF，只对 `CUSTOMER` 开放。请求体：

```json
{"rating": 5, "comment": "师傅很专业，换屏很快。"}
```

- 只能评价自己的工单，越权 `403`「只能评价自己的工单」。
- 工单必须已关单（`CLOSED`），否则 `409`「工单关单后才能评价」。
- `rating` 必须是 1–5 的整数，否则 `400`「rating 只能是 1 到 5」；`comment` 可空，最长 500 字，超长 `400`。
- 一单一评（`feedback.order_id` 唯一）：重复提交 `409`「该工单已评价」，并发撞唯一索引也按已评价处理。
- 成功返回刚写入的评价。

## GET /api/v1/stores（M6-L · 门店列表带缺件提示）

需登录。返回的门店对象比 `Store` 多一个 `shortageHint`：

```json
[{"id":1,"name":"河西店","address":"长沙市岳麓区枫林三路 1 号","openTime":"09:00","closeTime":"18:00","slotMinutes":30,"shortageHint":false}]
```

`shortageHint` 口径：备件与服务的对应关系没有建模，所以按门店判断——该店存在可用量（`qty - reserved`）≤ 0 的备件即为 `true`。前端据此显示黄色提示「可能缺件，到店确认」，只提示不阻断预约（BR-07）。

## SLA 计时与预警（M5，BR-06 / FR-S-01）

无独立端点，体现在工单与时间线：

- 建单（签到/walk-in）时按 `sla_policy`（缺省 `service_type.sla_hours`）算 `sla_due_at`，小时数按**营业时间**（周一至周六 09:00–18:00，周日休息）累加。
- 定时任务每 60 秒扫描：剩余 ≤20% 写一条 `SLA_WARN` 事件（「SLA 预警：剩余不足 20%（剩余 N 分钟）」）；超过截止写一条 `SLA_BREACH` 事件（「SLA 超时：已超 N 分钟，升级店长处理」）。每单每档只写一次，重复扫描不刷屏。
- 状态进入 `WAITING_PARTS` 按策略暂停计时（`sla_policy.pause_on_waiting_parts`，默认暂停）；恢复时把暂停的营业分钟累加到 `sla_paused_minutes` 并顺延 `sla_due_at`，事件 note 记「等待备件暂停 N 分钟，SLA 顺延」。

## POST /api/v1/admin/simulation/run（M7 · 仿真对比，规格 §11 / §12）

需登录，需 CSRF，仅管理员（其余 `403`「只有管理员可以运行仿真」）。请求体可整个省略或只传需要的字段（缺省用默认）：

```json
{"strategies": ["BASELINE_A", "BASELINE_B", "YOURS", "YOURS_NO_SLA"],
 "days": 30, "appointments": 3200, "seed": 20261216}
```

- `strategies` 可选，缺省跑全部 7 个：`BASELINE_A`（先到先得）、`BASELINE_B`（只看技能）、`YOURS`（完整策略）、`YOURS_NO_SLA`、`YOURS_NO_FAIRNESS`、`YOURS_NO_PARTS`、`YOURS_AGING6`；未知策略 `400`「未知策略：X（可选：…）」。
- `days` 1–90（默认 30）、`appointments` 1–20000（默认 3200）、`seed` 任意长整数（默认 20261216）；越界或非数字 `400`。
- 同一种子同配置结果完全一致（可复现）；全部为合成数据，响应与落盘文件均标注「模拟数据」。
- 一次同步计算（默认 7 策略约 4 秒；单策略约 1 秒内），返回 `SimulationReport`：

```json
{"days":30,"appointments":3200,"seed":20261216,"generatedAt":"2026-12-16T19:20:47.123",
 "results":[
  {"strategy":"YOURS","label":"Your · 完整策略","ablation":false,
   "appointments":3200,"noShows":311,"noShowRate":9.7,"orders":2889,
   "finished":2656,"unfinished":233,"abandoned":210,
   "avgWaitMinutes":57.8,"p95WaitMinutes":216.0,"slaRate":76.4,
   "avgOvertimeMinutes":79.7,"utilizationRate":100.0,"gini":0.082,
   "shortageCount":5,"shortageRate":0.2,"firstTimeFixRate":90.9}
 ],
 "csv":"…","markdown":"…",
 "csvPath":"C:\\Users\\ZhuanZ\\.mi-service-desk\\simulation\\simulation-20261216-192047.csv",
 "markdownPath":"C:\\Users\\ZhuanZ\\.mi-service-desk\\simulation\\simulation-20261216-192047.md"}
```

- `generatedAt` 为 ISO 本地时间**字符串**（项目 Jackson 没有 java.time 模块，不要改回 `LocalDateTime`，否则响应会在该字段处被截断）。
- `results` 每项 20 个字段；`csv` 为完整 CSV 文本（首行表头 + 每策略一行），`markdown` 为对比表（12 列表头 + 口径脚注，含「模拟数据」）。
- 落盘：系统属性 `mi.simulation.dir`，缺省 `${user.home}/.mi-service-desk/simulation/`，文件名 `simulation-yyyyMMdd-HHmmss.csv|.md`（UTF-8）；响应里 `csvPath/markdownPath` 为实际绝对路径。落盘失败不影响接口返回（路径为 `null`）。
- 默认配置实测（seed 20261216、30 天、3200 预约、3 店 3/3/2 技师、爽约 10%、紧急 15%、返修 5%、缺件 25%、库存 1/件、补货 540 分、诊断 15 分）：

| 策略 | finished | unfinished | abandoned | avgWait | p95 | slaRate | avgOT | util | gini | shortage | shortageRate | firstTimeFix |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| BASELINE_A | 1456 | 1433 | 1382 | 200.8 | 238.0 | 40.4 | 149.3 | 99.8 | 0.074 | 9 | 0.3 | 86.0 |
| BASELINE_B | 2456 | 433 | 396 | 114.1 | 233.0 | 58.9 | 123.9 | 100.0 | 0.088 | 46 | 1.6 | 88.3 |
| YOURS | 2656 | 233 | 210 | 57.8 | 216.0 | 76.4 | 79.7 | 100.0 | 0.082 | 5 | 0.2 | 90.9 |

  Your 相对 A：平均等待 −71.2%、SLA +36.0pp、P95 −9.2%；相对 B：平均等待 −49.3%、SLA +17.5pp、P95 −7.3%。消融：去备件检查缺件单 5→45、SLA 76.4→63.3；去公平项与完整策略几乎一致（默认参数下公平项影响可忽略，如实记录）。

## 并发与幂等验证（规格 §11.5）

```
mvn -o -Dtest=AppointmentConcurrencyTest test
```

连本机 MySQL，测试前后自动清理 `CONC-%` 预约与 `conc%` 临时顾客并回滚 `store_slot.booked`：200 线程抢 10 个时段×容量 4 共 40 个名额（结果 40 成功、160 冲突 `409`、不超卖）；同一 `Idempotency-Key` 10 线程并发只生成 1 单、10 次都返回同一单 `200`（`AppointmentServiceImpl.create` 撞唯一索引或幂等竞态时短轮询等插入方提交后返回同一单）。

## 前端页面（M7）

静态页面，放在 `src/main/webapp/`，与后端同源部署（基址同上）。

| 页面 | 作用 | 调用的接口 |
|---|---|---|
| `index.html` | 登录页，演示账号一键填充；按角色跳转（顾客 → `my.html`，员工 → `board.html`） | `POST /auth/login`、`GET /me`（已登录直接跳对应页面） |
| `board.html` | 工单看板：泳道、筛选、详情抽屉（派单建议、状态流转、备件）、卡片拖拽流转、指标看板视图（含管理员「仿真对比」面板）、walk-in 建单 | `GET /me`、`GET /orders`、`GET /orders/{id}/timeline`、`GET /orders/{id}/parts`、`GET /admin/parts`、`POST /orders/{id}/parts`、`GET /orders/{id}/dispatch-suggestion`、`POST /orders/{id}/assign`、`POST /orders/{id}/status`、`POST /orders`、`GET /dashboard/summary`、`POST /admin/simulation/run`、`GET /stores`、`GET /services`、`POST /auth/logout` |
| `my.html` | 顾客端：我的工单与预约、进度时间线（状态 / 技师 / 预计完成 / SLA 三档）、评价、预约（时段网格 + 缺件提示） | `GET /me`、`GET /orders/mine`、`GET /orders/{id}/timeline`、`GET /orders/{id}/feedback`、`POST /orders/{id}/feedback`、`GET /appointments`、`POST /appointments`、`POST /appointments/{id}/cancel`、`GET /stores`、`GET /services`、`GET /stores/{id}/slots`、`POST /auth/logout` |
| `assets/api.js` | 封装 `fetch`：同源 Cookie + `X-CSRF-Token`，基址相对 `api/v1` | — |
| `assets/bg-liquid-glass.mp4` | 背景视频（H.264，8 秒循环，页面静音播放） | — |

- 角色差异：`MANAGER`/`ADMIN` 才显示派单建议与派单按钮；`FRONT_DESK` 只做状态流转与建单；顾客账号不能进看板（接口 `403`）。

## 架构与迁移（M8）

- 架构规则由 ArchUnit 断言（`src/test/java/com/xiaomi/ArchitectureTest.java`，7 条）：
  `service`/`dao`/`dispatch`/`sla`/`simulation` 不得依赖 `jakarta.servlet`（G7）；核心包不得依赖 `com.xiaomi.web`；
  `dao` 不得依赖 `service`；`simulation` 只依赖 `model`、`DispatchScorer`/`QueueRanker`、`BusinessCalendar` 与共享的 `service.ApiException`；
  主代码全部位于 `com.xiaomi` 下（对面 `target/classes` 目录兜底）；核心包源码不得出现 servlet/spring 的 import。
  另 `web.SourceConsistencyTest` 做源码一致性冒烟（JobScheduler 的 M5 行为、幂等轮询、仿真类齐全、看板仿真面板与 api.js）。
- 跑全部测试（含连本机 MySQL 的并发/幂等测试，测试后自动清理回基线）：`mvn -o test`；只跑架构规则：`mvn -o test -Dtest=ArchitectureTest`。
- 演示脚本（规格 §16 八步，纯 Python 标准库，约 3 秒跑完）：`python src/main/webapp/demos/demo_section16.py`（先部署 war 并灌好 seed；会在库里建一条预约/工单/评价并完成它，需要复原可跑前 mysqldump、跑后恢复）。
- 迁移说明：`docs/migration-spring-boot.md`（分层与依赖方向、已具备前提、8 步迁移流程、会挡迁移的写法、回归口径、工作量粗估）。
