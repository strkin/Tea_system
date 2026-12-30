#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""
演示数据增强脚本（可选执行）

为演示环境补充更丰富的业务数据：
  - 2026-11-25 ~ 2026-12-30 的历史已完成订厢（含计时、账单、计费分段、时段占用、会话事件、储值流水）
  - 未来已支付预订（今天、元旦及周末）
  - 1 个正在计时中的包厢（松风）
  - 多罐存茶（在存 / 临期 / 已取回 / 报损 / 盘点调整，含取用流水）
  - 优惠券（未使用 / 已使用 / 已过期）
  - 顾客与客服、客服与同事/店长之间的会话消息

前提：
  1. 后端服务已启动（默认 http://localhost:8080），基础演示数据已由 data.sql 注入（会员 1~10、包厢 1~5）。
  2. 历史数据通过接口 /api/bookings/quote 计算金额与计费分段，因此结果与 BillingService 一致。
  3. 重复执行会自动跳过（历史订厢单号以 BD 开头作为标记）。

用法：
  python scripts/seed_demo_data.py
  环境变量：TEA_API（默认 http://localhost:8080/api）、MYSQL_BIN、DB_PASSWORD（默认 123456）
"""
import json
import os
import random
import subprocess
import sys
import tempfile
import urllib.error
import urllib.request
from datetime import date, datetime, timedelta
from decimal import Decimal, ROUND_HALF_UP

BASE = os.environ.get('TEA_API', 'http://localhost:8080/api')
_DEFAULT_MYSQL = 'C:/Program Files/MySQL/MySQL Server 8.0/bin/mysql.exe'
MYSQL = os.environ.get('MYSQL_BIN') or (_DEFAULT_MYSQL if os.path.exists(_DEFAULT_MYSQL) else 'mysql')
MYSQL_ARGS = [MYSQL, '-uroot', '-p' + os.environ.get('DB_PASSWORD', '123456'),
              '--default-character-set=utf8mb4', 'tea_room']

D0 = Decimal('0.00')
GIFT = {200: Decimal('20.00'), 500: Decimal('50.00'), 1000: Decimal('120.00'), 2000: Decimal('300.00')}
TODAY = date(2026, 12, 30)
rng = random.Random(20261230)


def D(v):
    if v is None:
        return D0
    if isinstance(v, Decimal):
        return v.quantize(Decimal('0.01'), ROUND_HALF_UP)
    return Decimal(str(v)).quantize(Decimal('0.01'), ROUND_HALF_UP)


def S(v):
    if v is None:
        return 'NULL'
    return "'" + str(v).replace('\\', '\\\\').replace("'", "''") + "'"


def DT(d):
    return "'" + d.strftime('%Y-%m-%d %H:%M:%S') + "'" if isinstance(d, datetime) else S(d)


def NUM(v):
    return 'NULL' if v is None else format(D(v), 'f')


def INT(v):
    return 'NULL' if v is None else str(int(v))


def dtm(s):
    return datetime.strptime(s, '%Y-%m-%d %H:%M:%S')


# ---------------- MySQL ----------------
def sql_query(q):
    r = subprocess.run(MYSQL_ARGS + ['-N', '-B', '-e', q], capture_output=True, text=True, encoding='utf-8')
    if r.returncode != 0:
        raise RuntimeError('MySQL 查询失败: ' + r.stderr)
    return [line.split('\t') for line in r.stdout.splitlines() if line.strip()]


def sql_exec(text):
    fd, path = tempfile.mkstemp(suffix='.sql')
    try:
        with os.fdopen(fd, 'w', encoding='utf-8', newline='\n') as f:
            f.write(text)
        with open(path, 'r', encoding='utf-8') as fin:
            r = subprocess.run(MYSQL_ARGS + ['-N', '-B'], stdin=fin, capture_output=True, text=True, encoding='utf-8')
        if r.returncode != 0:
            raise RuntimeError('MySQL 执行失败: ' + r.stderr)
    finally:
        try:
            os.remove(path)
        except OSError:
            pass


def max_id(table):
    return int(sql_query('SELECT COALESCE(MAX(id),0) FROM ' + table)[0][0])


# ---------------- HTTP ----------------
def api(method, path, token=None, data=None):
    req = urllib.request.Request(BASE + path,
                                 data=None if data is None else json.dumps(data).encode('utf-8'),
                                 method=method)
    req.add_header('Content-Type', 'application/json')
    if token:
        req.add_header('Authorization', 'Bearer ' + token)
    try:
        with urllib.request.urlopen(req, timeout=60) as resp:
            body = json.loads(resp.read().decode('utf-8'))
    except urllib.error.HTTPError as e:
        raw = e.read().decode('utf-8', 'replace')
        try:
            body = json.loads(raw)
        except Exception:
            raise RuntimeError('%s %s -> HTTP %s %s' % (method, path, e.code, raw))
    if body.get('code') != 0:
        raise RuntimeError('%s %s -> %s' % (method, path, body))
    return body.get('data')


def login(account):
    return api('POST', '/auth/login', None, {'account': account, 'password': '123456'})


def quote(room, member, start, end, use_pkg):
    return api('POST', '/bookings/quote', MGR, {
        'roomId': room, 'memberId': member,
        'startTime': start.strftime('%Y-%m-%d %H:%M:%S'),
        'endTime': end.strftime('%Y-%m-%d %H:%M:%S'),
        'usePackage': bool(use_pkg)})


# ================= 主流程 =================
def main():
    global MGR
    try:
        sys.stdout.reconfigure(encoding='utf-8', errors='replace')
    except Exception:
        pass

    if int(sql_query("SELECT COUNT(*) FROM t_booking WHERE booking_no LIKE 'BD%'")[0][0]) > 0:
        print('检测到已注入过演示历史数据（BD 开头的订厢单），本次跳过。')
        return

    rows = sql_query('SELECT id, nickname, phone FROM t_member ORDER BY id')
    members = {int(r[0]): r[1] for r in rows}
    phones = {int(r[0]): r[2] for r in rows}
    missing = [i for i in range(1, 11) if i not in members]
    if missing:
        raise SystemExit('缺少基础会员数据 %s，请先重启后端以执行 data.sql 中的新增演示数据。' % missing)
    rooms = sql_query('SELECT id, room_name FROM t_room ORDER BY id')
    print('会员 %d 位，包厢 %d 间' % (len(members), len(rooms)))

    MGR = login('manager')['token']

    c = {k: max_id(t) for k, t in [
        ('booking', 't_booking'), ('session', 't_usage_session'), ('bill', 't_bill'),
        ('seg', 't_billing_segment'), ('slot', 't_booking_slot'), ('event', 't_session_event'),
        ('txn', 't_wallet_transaction'), ('coupon', 't_coupon')]}
    seq = [0]

    def next_no(prefix, width=5):
        seq[0] += 1
        return prefix + ('%0' + str(width) + 'd') % seq[0]

    # ---------- 历史已完成订厢 ----------
    bookings, sessions, bills, segs, slots, events, txns, coupons = [], [], [], [], [], [], [], []
    wallet_cons = []
    used_coupon_members, manual_used = set(), set()
    USED_COUPONS = {
        3: {'name': '满300减50', 'type': 1, 'face': D(50), 'min': D(300)},
        6: {'name': '满200减20', 'type': 1, 'face': D(20), 'min': D(200)},
        8: {'name': '会员九折券', 'type': 2, 'face': D('0.90'), 'min': D(100)},
    }
    MANUAL_DISCOUNTS = {7: (D(15), '老顾客到店赠送茶点折让'), 10: (D(20), '包厢设备检修补偿')}
    WALLET_MEMBERS = {3, 4, 5, 6, 7, 8, 10}
    PLAYERS = [1, 2, 3, 4, 5, 6, 7, 8, 10]
    PLAYER_W = [3, 2, 4, 4, 4, 3, 4, 4, 3]

    def add_history(room, member, s, e, extend=None):
        qt = quote(room, member, s, e, False)
        qp = quote(room, member, s, e, True)
        use_pkg = D(qp['payableAmount']) < D(qt['payableAmount'])
        prepay = D((qp if use_pkg else qt)['payableAmount'])
        if extend is None:
            extend = rng.choice([0, 0, 0, 2, 5])
        checkout = e + timedelta(minutes=extend)
        fq = quote(room, member, s, checkout, use_pkg)
        orig = D(fq['originalAmount'])
        mdisc = D(fq.get('memberDiscount'))
        after_m = D(fq['payableAmount'])

        coupon_disc, manual_disc, adj_reason = D0, D0, None
        cu = USED_COUPONS.get(member)
        if cu and member not in used_coupon_members and orig >= cu['min']:
            if cu['type'] == 1:
                cd = min(cu['face'], after_m)
            else:
                cd = D(after_m * (Decimal('1') - cu['face']))
            if cd > 0:
                coupon_disc = D(cd)
                used_coupon_members.add(member)
                coupon_seq_for_bill = True
            else:
                coupon_seq_for_bill = False
        else:
            coupon_seq_for_bill = False
        md = MANUAL_DISCOUNTS.get(member)
        if md and member not in manual_used and orig >= D(120):
            manual_disc = D(min(md[0], max(D0, after_m - coupon_disc)))
            if manual_disc > 0:
                adj_reason = md[1]
                manual_used.add(member)
        payable = D(max(D0, after_m - coupon_disc - manual_disc))

        c['booking'] += 1
        bid = c['booking']
        c['session'] += 1
        sid = c['session']
        c['bill'] += 1
        billid = c['bill']

        created = s - timedelta(minutes=rng.randint(25, 150))
        settled = checkout + timedelta(minutes=rng.randint(2, 4))
        bk_no = next_no('BD')
        se_no = next_no('SD')
        bill_no = next_no('BILLD')

        due = D(payable - prepay)
        pay_method = 1
        if member in WALLET_MEMBERS and due > 0 and rng.random() < 0.5:
            pay_method = 2
            wallet_cons.append((checkout + timedelta(seconds=3), member, due, billid, bid))

        bookings.append([str(bid), S(bk_no), str(member), str(room), DT(s), DT(e),
                         '1' if use_pkg else '0', '3', NUM(prepay), NUM(prepay), '1', NUM(0),
                         S(str(rng.randint(100000, 999999))), NUM(0), 'NULL', DT(created), DT(checkout)])
        sessions.append([str(sid), S(se_no), str(bid), str(room), str(member), DT(s), DT(s),
                         DT(e), DT(checkout), '4', '0', NUM(0), DT(created), DT(checkout)])
        bills.append([str(billid), S(bill_no), str(sid), str(bid), str(member), NUM(orig), NUM(mdisc),
                      NUM(coupon_disc), NUM(manual_disc), NUM(payable), NUM(payable), str(pay_method),
                      '1', DT(settled), DT(settled), S(adj_reason), '1' if adj_reason else 'NULL'])
        for i, sg in enumerate(fq.get('segments') or []):
            c['seg'] += 1
            segs.append([str(c['seg']), str(billid), str(sid), str(int(sg['segmentType'])),
                         S(sg.get('segmentStart')), S(sg.get('segmentEnd')),
                         INT(sg.get('periodType')), NUM(sg.get('unitPrice')) if sg.get('unitPrice') is not None else 'NULL',
                         str(int(sg.get('durationMinutes') or 0)), NUM(sg.get('amount')),
                         str(int(sg.get('sortNo') or (i + 1))), DT(settled)])
        t = s
        while t < e:
            c['slot'] += 1
            slots.append([str(c['slot']), str(bid), str(room), DT(t), '30', DT(created)])
            t += timedelta(minutes=30)
        c['event'] += 1
        events.append([str(c['event']), str(sid), S('CHECKIN'), DT(s), 'NULL', str(room), '2',
                       S('核销开台，计时开始'), DT(s)])
        c['event'] += 1
        events.append([str(c['event']), str(sid), S('CHECKOUT'), DT(checkout), str(room), str(room), '2',
                       S('退厢结算，应付 %s 元（预付 %s 元）' % (format(payable, 'f'), format(prepay, 'f'))), DT(settled)])
        if coupon_seq_for_bill:
            c['coupon'] += 1
            coupons.append([str(c['coupon']), S(next_no('CPD')), str(member), S(cu['name']),
                            str(cu['type']), NUM(cu['face']), NUM(cu['min']), '1',
                            DT(settled - timedelta(days=15)), DT(settled + timedelta(days=10)),
                            str(billid), DT(settled), DT(settled - timedelta(days=15))])
        return payable

    occupied = {(2, date(2026, 12, 29)): [(datetime(2026, 12, 29, 17, 0), datetime(2026, 12, 29, 19, 30))]}

    def free(room, day, s, e):
        for (a, b) in occupied.get((room, day), []):
            if s < b and a < e:
                return False
        return True

    STARTS = [9 * 60, 9 * 60 + 30, 10 * 60, 10 * 60 + 30, 13 * 60, 13 * 60 + 30, 14 * 60, 14 * 60 + 30,
              15 * 60, 15 * 60 + 30, 16 * 60, 16 * 60 + 30, 17 * 60, 18 * 60, 18 * 60 + 30,
              19 * 60, 19 * 60 + 30, 20 * 60, 20 * 60 + 30]
    DURS = [90, 120, 150, 180, 210, 240]
    DUR_W = [1, 3, 4, 5, 3, 3]
    ROOMS_ALL = [1, 2, 3, 4, 5]
    ROOM_W = [5, 5, 5, 4, 4]

    d = date(2026, 11, 25)
    while d <= date(2026, 12, 29):
        weekend = d.weekday() >= 5
        if d >= date(2026, 12, 24):
            n = rng.randint(3, 4) if not weekend else rng.randint(5, 6)
        else:
            n = rng.randint(1, 3) if not weekend else rng.randint(3, 5)
        made, tries = 0, 0
        while made < n and tries < 400:
            tries += 1
            room = rng.choices(ROOMS_ALL, weights=ROOM_W)[0]
            start_min = rng.choice(STARTS)
            dur = rng.choices(DURS, weights=DUR_W)[0]
            end_min = start_min + dur
            if end_min > 23 * 60:
                continue
            s = datetime(d.year, d.month, d.day) + timedelta(minutes=start_min)
            e = s + timedelta(minutes=dur)
            if not free(room, d, s, e):
                continue
            occupied.setdefault((room, d), []).append((s, e))
            member = rng.choices(PLAYERS, weights=PLAYER_W)[0]
            add_history(room, member, s, e)
            made += 1
        d += timedelta(days=1)

    # 今日（12-30）上午已完成的一单：李小红 云溪 08:00-09:00
    today_s, today_e = datetime(2026, 12, 30, 8, 0), datetime(2026, 12, 30, 9, 0)
    occupied.setdefault((1, TODAY), []).append((today_s, today_e))
    add_history(1, 2, today_s, today_e, extend=0)

    # ---------- 储值模拟（充值与消费，保持余额、流水前后一致） ----------
    recharge_plan = [
        (datetime(2026, 11, 18, 19, 5), 5, 2000), (datetime(2026, 11, 19, 16, 45), 10, 2000),
        (datetime(2026, 11, 20, 10, 15), 3, 1000), (datetime(2026, 11, 21, 14, 20), 7, 1000),
        (datetime(2026, 11, 22, 15, 30), 4, 500), (datetime(2026, 11, 25, 9, 40), 6, 500),
        (datetime(2026, 11, 26, 11, 10), 8, 500),
        (datetime(2026, 12, 12, 13, 20), 5, 1000), (datetime(2026, 12, 15, 18, 30), 3, 500),
        (datetime(2026, 12, 16, 17, 5), 8, 200), (datetime(2026, 12, 18, 19, 15), 10, 500),
        (datetime(2026, 12, 19, 9, 50), 6, 200), (datetime(2026, 12, 20, 10, 0), 4, 200),
        (datetime(2026, 12, 22, 12, 10), 7, 500),
    ]
    evs = [('R', t, m, a) for (t, m, a) in recharge_plan]
    evs += [('C', t, m, due, billid, bid) for (t, m, due, billid, bid) in wallet_cons]
    evs.sort(key=lambda x: (x[1], 0 if x[0] == 'R' else 1))

    state = {m: {'p': D0, 'g': D0, 'ge': None} for m in WALLET_MEMBERS}

    def recharge_txn(m, amount, t):
        st = state[m]
        bonus = GIFT.get(int(amount), D0)
        st['p'] = D(st['p'] + D(amount))
        st['g'] = D(st['g'] + bonus)
        st['ge'] = t + timedelta(days=365)
        c['txn'] += 1
        txns.append([str(c['txn']), S(next_no('WD')), str(m), '1', NUM(amount), NUM(bonus),
                     NUM(st['p']), NUM(st['g']), 'NULL', 'NULL', 'NULL',
                     S('储值充值，赠送 ' + format(bonus, 'f')), DT(t)])

    for ev in evs:
        if ev[0] == 'R':
            _, t, m, amount = ev
            recharge_txn(m, amount, t)
        else:
            _, t, m, due, billid, bid = ev
            st = state[m]
            # 余额不足时自动补一笔充值（保证扣款成功且余额不为负）
            guard = 0
            while True:
                avail_gift = st['g'] if (st['g'] > 0 and (st['ge'] is None or st['ge'] >= t)) else D0
                if D(avail_gift + st['p']) >= due or guard > 5:
                    break
                guard += 1
                shortfall = D(due - avail_gift - st['p'])
                pick = 2000
                for a in (200, 500, 1000, 2000):
                    if D(a) + GIFT[a] >= shortfall:
                        pick = a
                        break
                recharge_txn(m, pick, t - timedelta(seconds=5))
                st = state[m]
            avail_gift = st['g'] if (st['g'] > 0 and (st['ge'] is None or st['ge'] >= t)) else D0
            gift_use = min(avail_gift, due)
            principal_use = D(due - gift_use)
            st['g'] = D(st['g'] - gift_use)
            st['p'] = D(st['p'] - principal_use)
            c['txn'] += 1
            txns.append([str(c['txn']), S(next_no('WD')), str(m), '3', NUM(principal_use), NUM(gift_use),
                         NUM(st['p']), NUM(st['g']), str(billid), str(bid), 'NULL', S('包厢消费补差'), DT(t)])

    # 已过期优惠券
    coupons.append([str(c['coupon'] + 1), S(next_no('CPD')), '4', S('满200减20'), '1', NUM(20), NUM(200), '2',
                   DT('2026-11-01 00:00:00'), DT('2026-11-30 23:59:59'), 'NULL', 'NULL', DT('2026-11-01 00:00:00')])
    coupons.append([str(c['coupon'] + 2), S(next_no('CPD')), '7', S('会员8.8折券'), '2', NUM('0.88'), NUM(150), '2',
                   DT('2026-11-15 00:00:00'), DT('2026-12-15 23:59:59'), 'NULL', 'NULL', DT('2026-11-15 00:00:00')])

    # ---------- 组装 SQL ----------
    def ins(table, cols, rows):
        out = []
        for i in range(0, len(rows), 80):
            chunk = rows[i:i + 80]
            out.append('INSERT INTO %s (%s) VALUES\n' % (table, ','.join(cols)) +
                       ',\n'.join('(' + ','.join(r) + ')' for r in chunk) + ';')
        return '\n'.join(out)

    sql = ['SET NAMES utf8mb4;', 'START TRANSACTION;']
    sql.append(ins('t_booking', ['id', 'booking_no', 'member_id', 'room_id', 'start_time', 'end_time',
                                 'use_package', 'status', 'total_amount', 'paid_amount', 'pay_method',
                                 'deposit_amount', 'entry_code', 'refund_amount', 'cancel_reason',
                                 'created_at', 'updated_at'], bookings))
    sql.append(ins('t_usage_session', ['id', 'session_no', 'booking_id', 'room_id', 'member_id',
                                       'checkin_time', 'billing_start_time', 'expected_release_time', 'checkout_time',
                                       'status', 'transfer_minutes', 'transfer_amount', 'created_at', 'updated_at'], sessions))
    sql.append(ins('t_bill', ['id', 'bill_no', 'session_id', 'booking_id', 'member_id', 'original_amount',
                              'member_discount', 'coupon_discount', 'manual_discount', 'payable_amount',
                              'paid_amount', 'pay_method', 'pay_status', 'settled_at', 'created_at',
                              'adjust_reason', 'adjust_by'], bills))
    sql.append(ins('t_billing_segment', ['id', 'bill_id', 'session_id', 'segment_type', 'segment_start',
                                         'segment_end', 'period_type', 'unit_price', 'duration_minutes',
                                         'amount', 'sort_no', 'created_at'], segs))

    sql.append(ins('t_booking_slot', ['id', 'booking_id', 'room_id', 'slot_start', 'slot_minutes', 'created_at'], slots))
    sql.append(ins('t_session_event', ['id', 'session_id', 'event_type', 'event_time', 'from_room_id',
                                       'to_room_id', 'operator_id', 'remark', 'created_at'], events))
    sql.append(ins('t_wallet_transaction', ['id', 'txn_no', 'member_id', 'txn_type', 'amount', 'gift_amount',
                                            'principal_after', 'gift_after', 'bill_id', 'booking_id',
                                            'operator_id', 'remark', 'created_at'], txns))
    sql.append(ins('t_coupon', ['id', 'coupon_code', 'member_id', 'coupon_name', 'discount_type', 'face_value',
                                'min_amount', 'status', 'valid_from', 'valid_to', 'used_bill_id', 'used_at',
                                'created_at'], coupons))

    created_meta = {3: '2026-11-10 10:00:00', 4: '2026-11-12 09:30:00', 5: '2026-11-08 11:00:00',
                    6: '2026-11-15 14:00:00', 7: '2026-11-11 16:20:00', 8: '2026-11-16 10:40:00',
                    9: '2026-10-20 09:00:00', 10: '2026-11-09 15:00:00'}
    for m, st in state.items():
        sql.append("UPDATE t_member SET principal_balance=%s, gift_balance=%s, gift_expire_at=%s, "
                   "created_at=%s, updated_at=%s WHERE id=%d;" % (
                       NUM(st['p']), NUM(st['g']), DT(st['ge']) if st['ge'] else 'NULL',
                       S(created_meta[m]), S(created_meta[m]), m))
    for m in (9,):
        if m not in state:
            sql.append("UPDATE t_member SET created_at=%s, updated_at=%s WHERE id=%d;" % (
                S(created_meta[m]), S(created_meta[m]), m))
    sql.append('COMMIT;')
    sql_exec('\n'.join(sql))
    print('历史数据已写入：订厢 %d 单，计时 %d 条，账单 %d 张，计费分段 %d 段，时段 %d 条，流水 %d 条，优惠券 %d 张' % (
        len(bookings), len(sessions), len(bills), len(segs), len(slots), len(txns), len(coupons)))

    # ---------- 通过接口补充：未来预订 / 正在计时 / 存茶 / 优惠券 / 客服会话 ----------
    def create_and_pay(member, room, s, e, pay='ONLINE'):
        qt = quote(room, member, s, e, False)
        qp = quote(room, member, s, e, True)
        use_pkg = D(qp['payableAmount']) < D(qt['payableAmount'])
        b = api('POST', '/bookings', MGR, {'memberId': member, 'roomId': room,
                                           'startTime': s.strftime('%Y-%m-%d %H:%M:%S'),
                                           'endTime': e.strftime('%Y-%m-%d %H:%M:%S'),
                                           'usePackage': use_pkg})
        api('POST', '/bookings/%s/pay' % b['id'], MGR, {'payMethod': pay})
        return b

    # 近几天已支付预订
    future = [
        (3, 1, datetime(2026, 12, 30, 14, 0), datetime(2026, 12, 30, 16, 0)),
        (6, 4, datetime(2026, 12, 30, 15, 0), datetime(2026, 12, 30, 17, 30)),
        (5, 2, datetime(2026, 12, 30, 19, 0), datetime(2026, 12, 30, 22, 0)),
        (4, 3, datetime(2026, 12, 31, 18, 0), datetime(2026, 12, 31, 22, 0)),
        (8, 5, datetime(2027, 1, 1, 14, 0), datetime(2027, 1, 1, 17, 0)),
        (1, 1, datetime(2027, 1, 1, 19, 0), datetime(2027, 1, 1, 21, 0)),
        (7, 3, datetime(2027, 1, 2, 14, 0), datetime(2027, 1, 2, 18, 0)),
        (10, 1, datetime(2027, 1, 2, 15, 0), datetime(2027, 1, 2, 17, 0)),
    ]
    future_cnt = 0
    for (m, r, s, e) in future:
        create_and_pay(m, r, s, e)
        future_cnt += 1
    print('已支付预订新增 %d 单' % future_cnt)

    # 今日正在计时：松风 09:00-11:30 周诗涵（核销开台）
    act_b = create_and_pay(8, 3, datetime(2026, 12, 30, 9, 0), datetime(2026, 12, 30, 11, 30))
    act_s = api('POST', '/sessions/checkin', MGR, {'bookingId': act_b['id']})
    print('正在计时：包厢 3 / 会话 %s' % act_s.get('sessionNo'))

    # ---------- 存茶 ----------
    def add_can(member, name, cat, grams, sday, shelf, remark):
        return api('POST', '/tea', MGR, {'memberId': member, 'teaName': name, 'category': cat,
                                         'totalGrams': grams, 'storageDate': sday, 'shelfLifeDays': shelf,
                                         'remark': remark})

    def tea_rows(storage_id, member, rows, remaining):
        stmts = []
        for (grams, at, remark) in rows:
            stmts.append("INSERT INTO t_tea_usage (storage_id, member_id, grams, used_at, operator_id, remark, created_at) "
                         "VALUES (%d, %d, %s, %s, 2, %s, %s);" % (
                             storage_id, member, NUM(grams), S(at), S(remark), S(at)))
        if remaining is not None:
            stmts.append("UPDATE t_tea_storage SET remaining_grams=%s WHERE id=%d;" % (NUM(remaining), storage_id))
        sql_exec('\n'.join(stmts))

    can = {}
    can['c2'] = add_can(3, '西湖龙井', '绿茶', 120, '2026-11-18', 365, '明前龙井，冷藏罐保存')
    can['c3'] = add_can(5, '安溪铁观音', '乌龙茶', 150, '2026-07-10', 180, '清香型，注意防潮')
    can['c4'] = add_can(4, '云南普洱', '黑茶', 357, '2026-09-01', 720, '熟普七子饼，整提拆饼寄存')
    can['c5'] = add_can(6, '正山小种', '红茶', 100, '2026-11-02', 365, '礼盒装拆封寄存')
    can['c6'] = add_can(7, '白毫银针', '白茶', 80, '2026-10-10', 180, '福鼎白茶')
    can['c7'] = add_can(8, '茉莉花茶', '花茶', 100, '2026-12-05', 180, '')
    can['c8'] = add_can(10, '凤凰单丛', '乌龙茶', 200, '2026-06-15', 214, '蜜兰香，请尽快取用')
    can['c9'] = add_can(5, '碧螺春', '绿茶', 60, '2026-12-10', 365, '新茶少量寄存')
    can['c10'] = add_can(3, '大红袍', '乌龙茶', 150, '2026-12-22', 365, '武夷岩茶')

    tea_rows(can['c2']['id'], 3, [(20, '2026-12-03 15:20:00', '包厢品饮取用'),
                                  (15, '2026-12-21 16:10:00', '包厢品饮取用')], 85)
    tea_rows(can['c3']['id'], 5, [(30, '2026-10-12 14:30:00', '包厢品饮取用'),
                                  (20, '2026-12-05 19:00:00', '包厢品饮取用')], 100)
    tea_rows(can['c4']['id'], 4, [(50, '2026-11-15 13:40:00', '茶会取用')], 307)
    api('POST', '/tea/%s/consume' % can['c5']['id'], MGR, {'grams': 40, 'remark': '包厢品饮取用'})
    api('POST', '/tea/%s/take-back' % can['c5']['id'], MGR, {})
    tea_rows(can['c6']['id'], 7, [(10, '2026-11-08 15:00:00', '包厢品饮取用')], 70)
    api('POST', '/tea/%s/loss' % can['c6']['id'], MGR, {'grams': 20, 'remark': '受潮板结报损'})
    tea_rows(can['c7']['id'], 8, [(30, '2026-12-19 20:15:00', '包厢品饮取用')], 70)
    tea_rows(can['c8']['id'], 10, [(50, '2026-11-28 18:20:00', '包厢品饮取用')], 150)
    api('POST', '/tea/%s/inventory' % can['c10']['id'], MGR, {'actualGrams': 145, 'remark': '月度盘点，盘亏 5 克'})
    print('存茶新增 %d 罐（含取回 1、报损 1、盘点 1）' % len(can))

    # ---------- 优惠券（未使用） ----------
    new_coupons = [
        (1, '满200减30', 1, 30, 200, 30), (2, '新客满100减10', 1, 10, 100, 30),
        (3, '满300减50', 1, 50, 300, 30), (4, '会员9折券', 2, '0.90', 100, 20),
        (5, '满500减80', 1, 80, 500, 45), (6, '会员8.8折券', 2, '0.88', 150, 15),
        (7, '满200减20', 1, 20, 200, 30), (10, '满400减60', 1, 60, 400, 30),
    ]
    for (m, name, typ, face, min_amt, days) in new_coupons:
        api('POST', '/coupons', MGR, {'memberId': m, 'couponName': name, 'discountType': typ,
                                      'faceValue': float(face), 'minAmount': min_amt, 'validDays': days})
    print('优惠券新发放 %d 张' % len(new_coupons))

    # ---------- 客服 / 同事会话 ----------
    KEFU = login('kefu')['token']
    CLERK = login('clerk')['token']
    tokens = {}

    def mtoken(member):
        if member not in tokens:
            tokens[member] = login(phones[member])['token']
        return tokens[member]

    def say(conv_id, token, content):
        return api('POST', '/chat/conversations/%s/messages' % conv_id, token, {'content': content})

    # 顾客 → 客服
    for member in (2, 3, 4, 5, 10):
        d = api('POST', '/chat/service', mtoken(member), {})
        cid = d['id']
        if member == 2:
            say(cid, mtoken(2), '你好，请问周末大包间还有空位吗？')
            say(cid, mtoken(2), '我们大概 6 个人，想订周六下午的。')
        elif member == 3:
            say(cid, mtoken(3), '请问储值的赠送金额有使用期限吗？')
            say(cid, KEFU, '您好，赠送金额自充值起 12 个月内有效，消费时优先抵扣赠送金额。')
            say(cid, mtoken(3), '好的，那包段和分时哪个更划算？')
        elif member == 4:
            say(cid, mtoken(4), '你好，我昨天下单的订单可以改约到周五晚上吗？')
        elif member == 5:
            say(cid, mtoken(5), '存茶可以帮朋友一起取用吗？')
            say(cid, KEFU, '可以的，取用时登记罐号与克数即可；如非本人取用，请提供寄存人手机号核实。')
        elif member == 10:
            say(cid, mtoken(10), '你好，消费后怎么开发票？')
        print('  会话 #%s 顾客 %s 已初始化' % (cid, members[member]))

    # 同事会话：客服 ↔ 店长，店长 ↔ 店员
    c1 = api('POST', '/chat/conversations', KEFU, {'type': 'INTERNAL', 'staffId': 1})
    say(c1['id'], MGR, '小林，今天预订的顾客比较多，消息注意及时回复。')
    say(c1['id'], KEFU, '收到，店长。')
    say(c1['id'], MGR, '好的，有处理不了的随时找我。')
    c2 = api('POST', '/chat/conversations', MGR, {'type': 'INTERNAL', 'staffId': 2})
    say(c2['id'], MGR, '小周，下午三点有一单大包，提前把茶具准备好。')
    say(c2['id'], CLERK, '好的，我两点半前准备好。')
    print('同事会话已初始化')

    # ---------- 汇总 ----------
    counts = sql_query("SELECT (SELECT COUNT(*) FROM t_booking), (SELECT COUNT(*) FROM t_bill), "
                       "(SELECT COUNT(*) FROM t_usage_session), (SELECT COUNT(*) FROM t_wallet_transaction), "
                       "(SELECT COUNT(*) FROM t_tea_storage), (SELECT COUNT(*) FROM t_coupon), "
                       "(SELECT COUNT(*) FROM t_chat_conversation), (SELECT COUNT(*) FROM t_chat_message)")[0]
    print('注入完成：订厢 %s / 账单 %s / 计时 %s / 储值流水 %s / 存茶 %s / 优惠券 %s / 会话 %s / 消息 %s' % tuple(counts))
    try:
        st = api('GET', '/stats/overview?from=2026-12-24&to=2026-12-30', MGR)
        print('近 7 天统计：营收 %s 元，结算 %s 单，客单价 %s 元，复购率 %s%%，会员 %s 位' % (
            st['totalRevenue'], st['orderCount'], st['avgTicket'], st['repurchaseRate'], st['memberCount']))
    except Exception as e:
        print('统计接口读取失败（可忽略）：', e)


if __name__ == '__main__':
    main()
