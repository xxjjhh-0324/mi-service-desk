"""规格 §16 演示脚本（5 分钟走通）。纯 Python 3 标准库（urllib + cookiejar），不依赖第三方包。

前提：Tomcat 已部署最新 war、MySQL 可用、演示数据已灌（seed.sql）。
用法：
    python demo_section16.py
    python demo_section16.py --base http://127.0.0.1:8888/mi-service-desk

八步（输出带 === 第 N 步 === 标题）：
 1 顾客登录，选门店/服务/时段，看到剩余容量，预约成功
 2 前台签到，建单；工单进入队列
 3 店长看派单建议（技师 + 理由），自动派单后手动改派一次，时间线留痕
 4 技师接单、诊断、预留备件；转 WAITING_PARTS 再恢复 REPAIRING，顾客时间线可见
 5 SLA 看板：GET /dashboard/summary（80% 预警 / 100% 升级事件在工单时间线里）
 6 完单 COMPLETED -> 顾客取机 PICKED_UP -> 关单 CLOSED -> 顾客 5 星评价
 7 仿真报告：POST /admin/simulation/run（默认 7 策略 30 天 3200 预约 seed 20261216）
 8 ArchUnit 架构规则 + API 快照（说明可迁 Spring Boot）

注意：脚本会在库里新建一条预约/工单/评价并完成它，结束时打印 DEMO_DONE order=<id>；
想恢复干净基线，跑前用 mysqldump 备份、跑完恢复即可（本次验收就是这么做的）。
"""
import http.cookiejar
import json
import sys
import time
import urllib.error
import urllib.request

BASE = 'http://127.0.0.1:8888/mi-service-desk'


class Client:
    """带 Cookie 与 CSRF 的最小 HTTP 客户端。"""

    def __init__(self, base=BASE):
        self.base = base
        self.jar = http.cookiejar.CookieJar()
        self.opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(self.jar))
        self.csrf = None

    def call(self, method, path, body=None, headers=None):
        data = None
        h = dict(headers or {})
        if body is not None:
            handler = body if isinstance(body, (bytes, bytearray)) else json.dumps(body, ensure_ascii=False).encode('utf-8')
            data = handler
            h.setdefault('Content-Type', 'application/json; charset=utf-8')
        if self.csrf and method != 'GET':
            h['X-CSRF-Token'] = self.csrf
        req = urllib.request.Request(self.base + path, data=data, headers=h, method=method)
        try:
            with self.opener.open(req, timeout=60) as r:
                return r.status, r.read().decode('utf-8')
        except urllib.error.HTTPError as e:
            return e.code, e.read().decode('utf-8', 'replace')

    def login(self, username, password='demo123'):
        status, text = self.call('POST', '/api/v1/auth/login', {'username': username, 'password': password})
        if status != 200:
            raise AssertionError('登录失败 %s -> %s %s' % (username, status, text[:200]))
        payload = json.loads(text)
        self.csrf = payload['data']['csrfToken']
        return payload['data']['user']


def demo(base):
    print('=== 第 1 步：顾客登录，选门店/服务/时段，看到剩余容量，预约成功 ===')
    cust = Client(base)
    user = cust.login('cust1')
    print('  顾客登录：', user['displayName'], user['role'])
    status, text = cust.call('GET', '/api/v1/stores')
    stores = json.loads(text)['data']
    store = next(s for s in stores if s['name'] == '河西店')
    print('  门店：', store['name'], store['openTime'], '-', store['closeTime'], '缺件提示=', store.get('shortageHint'))
    status, text = cust.call('GET', '/api/v1/services')
    services = json.loads(text)['data']
    service = next(s for s in services if s['name'] == '系统与软件')
    print('  服务：', service['name'], service['durationMin'], '分钟, SLA', service['slaHours'], '小时')

    # 找一个明天 09:00 起、还有容量的时段
    tomorrow = time.strftime('%Y-%m-%d', time.localtime(time.time() + 86400))
    status, text = cust.call('GET', '/api/v1/stores/%d/slots?date=%s' % (store['id'], tomorrow))
    slots = json.loads(text)['data']['slots']
    slot = next(s for s in slots if s['available'])
    print('  时段（%s）：选 %s，容量 %d，已约 %d，剩 %d' % (
        tomorrow, slot['slotStart'], slot['capacity'], slot['booked'], slot['remaining']))
    status, text = cust.call('POST', '/api/v1/appointments', {
        'storeId': store['id'], 'serviceTypeId': service['id'], 'slotStart': slot['slotStart'], 'note': '演示：屏幕偶尔闪'})
    assert status == 200, (status, text[:300])
    appt = json.loads(text)['data']
    print('  预约成功：id=%s 状态=%s %s ~ %s' % (appt['id'], appt['status'], appt['slotStart'], appt['slotEnd']))

    print('=== 第 2 步：前台签到，建单；工单进入队列 ===')
    front = Client(base)
    front.login('front1')
    status, text = front.call('POST', '/api/v1/appointments/%d/check-in' % appt['id'])
    assert status == 200, (status, text[:300])
    order = json.loads(text)['data']
    print('  建单：', order['orderNo'], '状态=', order['status'], '工单 id=', order['id'])

    print('=== 第 3 步：店长看派单建议，手动改派一次，展示留痕 ===')
    mgr = Client(base)
    mgr.login('manager1')
    status, text = mgr.call('GET', '/api/v1/orders/%d/dispatch-suggestion' % order['id'])
    assert status == 200, (status, text[:300])
    sug = json.loads(text)['data']
    print('  建议：', sug['message'])
    for c in sug['candidates']:
        print('    候选 %s 评分 %.3f 理由=%s' % (c['displayName'], c['score'], c['reasons']))
    print('  队列：', [(q['position'], q['orderNo'], q['priority'], q['score']) for q in sug['queue']])

    # 优先派给建议第一名（自动派单），再手动改派给另一名技师，展示两种留痕
    status, text = mgr.call('POST', '/api/v1/orders/%d/assign' % order['id'], {'technicianId': None})
    assert status == 200, (status, text[:300])
    auto = json.loads(text)['data']
    print('  自动派单：', auto['technicianName'])
    status, text = mgr.call('GET', '/api/v1/orders/%d/dispatch-suggestion' % order['id'])
    others = [c for c in json.loads(text)['data']['candidates'] if c['technicianId'] != auto['technicianId']]
    manual = None
    if others:
        manual = others[0]
        # 改派仅允许 ASSIGNED 且不是同一人；带原因
        status, text = mgr.call('POST', '/api/v1/orders/%d/assign' % order['id'],
                                {'technicianId': manual['technicianId'], 'reason': '演示：顾客指定改派'})
        assert status == 200, (status, text[:300])
        print('  手动改派：', manual['displayName'], '原因：演示：顾客指定改派')
    status, text = mgr.call('GET', '/api/v1/orders/%d/timeline' % order['id'])
    for ev in json.loads(text)['data']:
        if ev['eventType'] == 'ASSIGN':
            print('  留痕：', ev['actorName'], '|', ev['note'])

    tech = Client(base)
    tech_name = manual['displayName'] if manual else auto['technicianName']
    tech_user = {'技师张伟': 'tech1', '技师刘洋': 'tech2', '技师陈晨': 'tech3', '技师赵磊': 'tech4',
                 '技师孙蕾': 'tech5', '技师周航': 'tech6', '技师吴倩': 'tech7', '技师郑凯': 'tech8'}[tech_name]
    tech.login(tech_user)
    print('  接单技师登录：', tech_name, '(', tech_user, ')')

    print('=== 第 4 步：技师接单、诊断、领件；库存不足时转 WAITING_PARTS，顾客时间线可见 ===')
    status, text = tech.call('POST', '/api/v1/orders/%d/status' % order['id'], {'toStatus': 'DIAGNOSING', 'note': '开始诊断'})
    assert status == 200, (status, text[:300])
    print('  诊断：', json.loads(text)['data']['status'])
    # 预留备件（屏幕总成 1 件），再消耗
    status, text = tech.call('POST', '/api/v1/orders/%d/parts' % order['id'],
                             {'action': 'RESERVE', 'partId': 1, 'qty': 1, 'note': '演示：预留屏幕总成'})
    print('  预留备件：', status, text[:160])
    status, text = tech.call('POST', '/api/v1/orders/%d/status' % order['id'],
                             {'toStatus': 'WAITING_PARTS', 'note': '演示：缺料等待备件'})
    assert status == 200, (status, text[:300])
    print('  转等待备件：', json.loads(text)['data']['status'])
    status, text = cust.call('GET', '/api/v1/orders/%d/timeline' % order['id'])
    timeline = json.loads(text)['data']
    print('  顾客时间线（最近）：', timeline[-1]['toStatus'] if timeline[-1].get('toStatus') else timeline[-1]['eventType'],
          '|', timeline[-1].get('note'))
    status, text = tech.call('POST', '/api/v1/orders/%d/status' % order['id'], {'toStatus': 'REPAIRING', 'note': '备件到齐，继续维修'})
    print('  恢复维修：', status, json.loads(text)['data']['status'] if status == 200 else text[:160])

    print('=== 第 5 步：SLA 看板：80% 预警、100% 升级；店长处理 ===')
    status, text = mgr.call('GET', '/api/v1/dashboard/summary')
    summary = json.loads(text)['data']
    print('  看板 date=%s 当日工单=%d SLA=%s' % (summary['date'], summary['orderCount'], summary['sla']))

    print('=== 第 6 步：完单、顾客取机、评价 ===')
    body = {}
    for to in ('COMPLETED', 'PICKED_UP', 'CLOSED'):
        status, text = tech.call('POST', '/api/v1/orders/%d/status' % order['id'], {'toStatus': to, 'note': '演示：' + to})
        if status != 200:
            # PICKED_UP 可能只允许前台/店长，交给前台
            status, text = front.call('POST', '/api/v1/orders/%d/status' % order['id'], {'toStatus': to, 'note': '演示：' + to})
        print('  ->', to, status, json.loads(text)['data']['status'] if status == 200 else text[:200])
    status, text = cust.call('POST', '/api/v1/orders/%d/feedback' % order['id'], {'rating': 5, 'comment': '演示：师傅很专业'})
    print('  评价：', status, text[:160])
    status, text = cust.call('GET', '/api/v1/orders/mine')
    mine = json.loads(text)['data']
    row = next((o for o in mine if o['id'] == order['id']), None)
    print('  顾客「我的工单」：', row['orderNo'], row['status'] if row else None)

    print('=== 第 7 步：打开仿真报告：自动派单 vs 人工，等待/SLA/Gini 对比 ===')
    admin = Client(base)
    admin.login('admin')
    status, text = admin.call('POST', '/api/v1/admin/simulation/run', {})
    sim = json.loads(text)['data']
    print('  仿真 %d 天 / %d 预约 / seed=%s · 生成于 %s' % (sim['days'], sim['appointments'], sim['seed'], sim['generatedAt']))
    for r in sim['results'][:3]:
        print('    %-16s avgWait=%s p95=%s SLA=%s%% gini=%s' % (r['strategy'], r['avgWaitMinutes'], r['p95WaitMinutes'],
                                                              r['slaRate'], r['gini']))
    print('  CSV 落盘：', sim.get('csvPath'))

    print('=== 第 8 步：打开 ArchUnit / API 快照，说明可迁 Spring Boot ===')
    print('  ArchUnit：mvn -o test -Dtest=ArchitectureTest（service/dao/dispatch/sla/simulation 不依赖 Servlet；')
    print('            核心包不依赖 web；dao 不依赖 service；simulation 只依赖 model 与 dispatch/sla 纯函数）')
    print('  API 快照：docs/api-snapshot.md（同一组 API 作为迁移回归基线）')
    return order['id']


if __name__ == '__main__':
    base = BASE
    if len(sys.argv) >= 3 and sys.argv[1] == '--base':
        base = sys.argv[2]
    oid = demo(base)
    print('DEMO_DONE order=%s' % oid)
