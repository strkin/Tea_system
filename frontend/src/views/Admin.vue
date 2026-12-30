<template>
  <div>
    <div class="topbar">
      <div class="brand">茶 · 共享茶室运营台</div>
      <div class="user">
        <NotificationBell />
        <span>{{ roleName }}：{{ userName }}</span>
        <span v-if="storeStatus.resting" style="background:#c74a4a;color:#fff;padding:2px 10px;border-radius:12px;font-size:12px;font-weight:700">店铺休息中</span>
        <span v-if="canManage" class="link" @click="toggleStoreRest">{{ storeStatus.resting ? '恢复营业' : '店铺休息' }}</span>
        <span class="link" @click="changePwdVisible = true">修改密码</span>
        <span class="link" @click="logout">退出登录</span>
      </div>
    </div>

    <div class="page-wrap">
      <el-alert v-if="storeStatus.resting" type="warning" :closable="false" show-icon style="margin-bottom:12px"
        title="店铺当前休息中：顾客端已暂停新预订、改约与开台；可点击右上角“恢复营业”恢复。" />
      <el-tabs v-model="tab" @tab-change="onTabChange">
        <!-- ================= 运营台 ================= -->
        <el-tab-pane label="运营台" name="ops">
          <div class="ops-summary">
            <div class="ops-stat"><div class="num">{{ opsSummary.free }}</div><div class="lab">空闲包厢</div></div>
            <div class="ops-stat warm"><div class="num">{{ opsSummary.inUse }}</div><div class="lab">计时中包厢</div></div>
            <div class="ops-stat core"><div class="num">{{ estTotal }}</div><div class="lab">计时中预估（元）</div></div>
            <div class="ops-stat"><div class="num">{{ opsSummary.waiting }}</div><div class="lab">已支付待核销</div></div>
            <div class="ops-stat"><div class="num">{{ opsSummary.todayRevenue }}</div><div class="lab">今日实收（元）</div></div>
          </div>
          <div class="card">
            <div class="card-title">包厢实时状态 <span class="muted">空闲可预订 · 在用计费中 · 每 3 秒自动刷新
              <el-button size="small" style="margin-left:8px" @click="runNotifyTasks">立即检查提醒</el-button></span></div>
            <div class="room-grid">
              <div v-for="r in rooms" :key="r.id" class="room-card" :class="{ use: r.status === 2, fix: r.status === 3 }">
                <div class="name">{{ r.roomName }} <span class="muted">{{ r.roomNo }}</span></div>
                <div class="meta">{{ r.roomType }} · {{ r.capacity }} 人<br />{{ r.equipment || '—' }}</div>
                <div class="mt8 flex">
                  <el-tag size="small" :type="roomTag(r.status)">{{ roomStatus(r.status) }}</el-tag>
                  <span v-if="sessionOfRoom(r.id)" class="muted">{{ sessionOfRoom(r.id).memberName }} · 至 {{ sessionOfRoom(r.id).expectedReleaseTime.slice(11, 16) }}</span>
                </div>
              </div>
            </div>
          </div>

          <div class="card">
            <div class="card-title">新建订厢 <span class="muted">营业时间每日 08:00–22:00 · 以 30 分钟为单位，先选日期再选起止时间</span></div>
            <div class="book-form">
              <div class="bf-item">
                <label>会员</label>
                <el-select v-model="bookForm.memberId" placeholder="选择会员" style="width:100%">
                  <el-option v-for="m in members" :key="m.id" :label="m.nickname + '（' + m.phone + '）'" :value="m.id" />
                </el-select>
              </div>
              <div class="bf-item">
                <label>包厢</label>
                <el-select v-model="bookForm.roomId" placeholder="选择包厢" style="width:100%">
                  <el-option v-for="r in rooms" :key="r.id" :label="r.roomName + '（' + r.roomType + '）'" :value="r.id" :disabled="r.status === 3" />
                </el-select>
              </div>
              <div class="bf-item full">
                <label>订厢日期与时间</label>
                <DateTimeRange v-model="bookForm.range" />
              </div>
              <div class="bf-actions">
                <span style="flex:1"></span>
                <el-button @click="doQuote">试算</el-button>
                <el-button type="primary" @click="createBooking">创建订厢</el-button>
              </div>
            </div>
            <div v-if="quoteTime" class="admin-plan-row">
              <span class="muted">计费方式</span>
              <button type="button" class="admin-plan" :class="{ active: !bookForm.usePackage }" @click="bookForm.usePackage = false">
                分时价 ￥{{ money(quoteTime.payableAmount) }}
                <el-tag v-if="cheaperPlan === 'time'" size="small" type="success" round effect="dark">更省</el-tag>
              </button>
              <button v-if="adminPkgAvailable" type="button" class="admin-plan" :class="{ active: bookForm.usePackage }" @click="bookForm.usePackage = true">
                包段价 ￥{{ money(quotePkg.payableAmount) }}
                <el-tag v-if="cheaperPlan === 'pkg'" size="small" type="success" round effect="dark">更省</el-tag>
              </button>
            </div>
            <div v-if="quoteInfo" class="quote-line">
              试算：{{ quoteInfo.totalMinutes }} 分钟，原价 ￥{{ money(quoteInfo.originalAmount) }}，会员折扣 -￥{{ money(quoteInfo.memberDiscount) }}，
              <b>应付 ￥{{ money(quoteInfo.payableAmount) }}</b>
              <span v-if="quoteInfo.packageUsed">（已用包段价）</span>
              <span v-for="(s, i) in quoteInfo.segments" :key="i" class="seg-chip">[{{ segType(s.segmentType) }} {{ s.durationMinutes }}分 ￥{{ money(s.amount) }}]</span>
            </div>
            <p class="muted mt8">新订厢需先支付后才能核销开台；取消按距离开场时间分档退款，开场前可改约。</p>
          </div>

          <div class="card">
            <div class="card-title">订厢单
              <span class="flex">
                <span class="muted" style="font-weight:400">共 {{ bookingsPager.total }} 单</span>
                <el-button size="small" @click="loadBase">刷新</el-button>
              </span>
            </div>
            <div class="filter-bar">
              <el-input v-model="bookingFilter.keyword" clearable placeholder="单号 / 顾客 / 手机号 / 包厢 / 入场码" style="width:250px" />
              <el-select v-model="bookingFilter.status" clearable placeholder="全部状态" style="width:120px">
                <el-option v-for="o in bookingStatusOptions" :key="o.value" :label="o.label" :value="o.value" />
              </el-select>
              <el-select v-model="bookingFilter.roomId" clearable placeholder="全部包厢" style="width:120px">
                <el-option v-for="r in rooms" :key="r.id" :label="r.roomName" :value="r.id" />
              </el-select>
              <DaySlotFilter v-model="bookingFilter.range" />
              <el-button @click="resetBookingFilter">重置</el-button>
              <span class="muted filter-count">筛选结果 {{ bookingsPager.total }} / {{ bookings.length }} 单</span>
            </div>
            <el-table :data="bookingsPager.rows" size="small" border empty-text="暂无符合条件的订厢单">
              <el-table-column label="单号" prop="bookingNo" min-width="150" />
              <el-table-column label="顾客" prop="memberName" width="90" />
              <el-table-column label="包厢" prop="roomName" width="80" />
              <el-table-column label="时段" min-width="170">
                <template #default="{ row }">{{ row.startTime.slice(5, 16) }} ~ {{ row.endTime.slice(11, 16) }}</template>
              </el-table-column>
              <el-table-column label="金额" prop="totalAmount" width="80" align="right" />
              <el-table-column label="状态" width="86">
                <template #default="{ row }"><el-tag size="small" :type="bookingTag(row.status)">{{ bookingStatus(row.status) }}</el-tag></template>
              </el-table-column>
              <el-table-column label="入场码" prop="entryCode" width="82" />
              <el-table-column label="操作" min-width="240">
                <template #default="{ row }">
                  <template v-if="row.status === 0">
                    <el-button size="small" type="primary" @click="payBooking(row, 'WALLET')">余额支付</el-button>
                    <el-button size="small" @click="payBooking(row, 'ONLINE')">在线支付</el-button>
                  </template>
                  <el-button v-if="row.status === 1" size="small" type="success" @click="openCheckin(row)">核销开台</el-button>
                  <el-button v-if="row.status === 0 || row.status === 1" size="small" @click="openReschedule(row)">改约</el-button>
                  <el-button v-if="row.status === 0 || row.status === 1" size="small" danger plain @click="cancelBooking(row)">取消</el-button>
                  <span v-if="row.status >= 2" class="muted">{{ row.status === 4 && row.refundAmount > 0 ? '已退 ￥' + row.refundAmount : '—' }}</span>
                </template>
              </el-table-column>
            </el-table>
            <AppPager v-model:page="bookingsPager.page" v-model:size="bookingsPager.size" :total="bookingsPager.total" />
          </div>

          <div class="card">
            <div class="card-title">在用计时 <span class="muted">按分钟实时计费 · 续时、换厢、退厢结算（预估每 5 秒刷新，以结算账单为准）</span></div>
            <el-table :data="sessions" size="small" border empty-text="暂无在用包厢">
              <el-table-column label="顾客" prop="memberName" width="90" />
              <el-table-column label="当前包厢" prop="roomName" width="90" />
              <el-table-column label="计费方式" width="86">
                <template #default="{ row }"><el-tag size="small" round effect="plain" :type="row.usePackage === 1 ? 'warning' : 'info'">{{ row.usePackage === 1 ? '包段价' : '分时价' }}</el-tag></template>
              </el-table-column>
              <el-table-column label="核销时间" prop="checkinTime" width="150" />
              <el-table-column label="已用时长" width="100">
                <template #default="{ row }"><span class="live-elapsed" :class="{ over: row.status === 5 || Number(estOf(row).overtimeMinutes) > 0 }">{{ elapsedClock(row) }}</span></template>
              </el-table-column>
              <el-table-column label="当前预估" width="112" align="right">
                <template #default="{ row }">
                  <b class="live-fee">￥{{ estFee(row) }}</b>
                  <div v-if="Number(estOf(row).overtimeMinutes) > 0" class="over-note">超时 {{ estOf(row).overtimeMinutes }} 分</div>
                  <div v-else-if="estOf(row).billingMinutes" class="muted" style="font-size:11px">计 {{ estOf(row).billingMinutes }} 分</div>
                </template>
              </el-table-column>
              <el-table-column label="预计释放" prop="expectedReleaseTime" width="150" />
              <el-table-column label="状态" width="86">
                <template #default="{ row }"><el-tag size="small" :type="row.status === 5 ? 'danger' : row.status === 2 ? 'warning' : 'success'">{{ sessionStatus(row.status) }}</el-tag></template>
              </el-table-column>
              <el-table-column label="操作" min-width="330">
                <template #default="{ row }">
                  <el-button v-if="row.status === 1" size="small" plain @click="toggleLeave(row, 'leave')">临时离场</el-button>
                  <el-button v-if="row.status === 2" size="small" type="success" plain @click="toggleLeave(row, 'return')">返回</el-button>
                  <el-button size="small" @click="openExtend(row)">续时</el-button>
                  <el-button size="small" @click="openChange(row)">换厢</el-button>
                  <el-button size="small" type="warning" @click="openCheckout(row)">退厢结算</el-button>
                </template>
              </el-table-column>
            </el-table>
          </div>

          <div class="card">
            <div class="card-title">账单记录
              <span class="flex">
                <span class="muted" style="font-weight:400">共 {{ billsPager.total }} 张</span>
                <el-button size="small" @click="loadBase">刷新</el-button>
              </span>
            </div>
            <div class="filter-bar">
              <el-input v-model="billFilter.keyword" clearable placeholder="账单号 / 顾客 / 手机号 / 包厢 / 订厢单号" style="width:270px" />
              <el-select v-model="billFilter.payMethod" clearable placeholder="支付方式" style="width:120px">
                <el-option label="在线支付" :value="1" />
                <el-option label="储值余额" :value="2" />
              </el-select>
              <DaySlotFilter v-model="billFilter.range" />
              <el-button @click="resetBillFilter">重置</el-button>
              <span class="muted filter-count">筛选结果 {{ billsPager.total }} / {{ bills.length }} 张</span>
            </div>
            <el-table :data="billsPager.rows" size="small" border empty-text="暂无符合条件的账单">
              <el-table-column label="账单号" prop="billNo" min-width="170" />
              <el-table-column label="顾客" prop="memberName" width="90" />
              <el-table-column label="包厢" prop="roomName" width="80" />
              <el-table-column label="原价" prop="originalAmount" width="80" align="right" />
              <el-table-column label="实付" prop="paidAmount" width="80" align="right" />
              <el-table-column label="结算时间" prop="settledAt" width="150" />
              <el-table-column label="操作" width="80">
                <template #default="{ row }"><el-button size="small" link type="primary" @click="openBill(row)">查看明细</el-button></template>
              </el-table-column>
            </el-table>
            <AppPager v-model:page="billsPager.page" v-model:size="billsPager.size" :total="billsPager.total" />
          </div>
        </el-tab-pane>

        <!-- ================= 包厢与价格 ================= -->
        <el-tab-pane label="包厢与价格" name="rooms">
          <div class="card">
            <div class="card-title">包厢档案 <el-button size="small" type="primary" style="background:#14524c" @click="openRoom()">新增包厢</el-button></div>
            <el-table :data="rooms" size="small" border>
              <el-table-column label="编号" prop="roomNo" width="90" />
              <el-table-column label="名称" prop="roomName" width="100" />
              <el-table-column label="类型" prop="roomType" width="80" />
              <el-table-column label="容量" prop="capacity" width="70" />
              <el-table-column label="设备" prop="equipment" min-width="200" />
              <el-table-column label="状态" width="90">
                <template #default="{ row }"><el-tag size="small" :type="roomTag(row.status)">{{ roomStatus(row.status) }}</el-tag></template>
              </el-table-column>
              <el-table-column label="操作" min-width="230">
                <template #default="{ row }">
                  <el-button size="small" @click="openRoom(row)">编辑</el-button>
                  <el-button size="small" type="primary" @click="openPrice(row)">价格规则</el-button>
                  <el-button v-if="row.status !== 3" size="small" danger plain @click="toggleFix(row, 3)">设为维护</el-button>
                  <el-button v-else size="small" type="success" @click="toggleFix(row, 0)">恢复营业</el-button>
                </template>
              </el-table-column>
            </el-table>
          </div>

          <div class="card" v-if="canManage">
            <div class="card-title">运营规则 <span class="muted">保存后立即生效：待支付超时、退改档位、提醒提前量与爽约限制</span></div>
            <div class="rules-grid">
              <div v-for="cfg in configs" :key="cfg.cfgKey" class="rule-item">
                <label>{{ cfg.cfgName }}</label>
                <div class="rule-input">
                  <el-input-number v-model="cfg._val" :min="cfg.minValue" :max="cfg.maxValue" :step="1" controls-position="right" style="width:118px" />
                  <span class="muted">{{ cfg.cfgUnit }}</span>
                </div>
              </div>
            </div>
            <div class="flex" style="margin-top:14px">
              <el-button type="primary" @click="saveConfigs">保存规则</el-button>
              <el-button @click="loadConfigs">还原</el-button>
              <span class="muted">全额退款需早于开场 N 小时；早于半额档时间按指定比例退款；待支付超过 N 分钟自动取消并释放时段；爽约达到限制次数将禁止预订 N 天（次数填 0 表示不限制）。</span>
            </div>
          </div>
        </el-tab-pane>

        <!-- ================= 会员与储值 ================= -->
        <el-tab-pane label="会员与储值" name="members">
          <div class="card">
            <div class="card-title">会员档案
              <span class="muted" style="font-weight:400">共 {{ membersPager.total }} 位</span>
            </div>
            <el-table :data="membersPager.rows" size="small" border>
              <el-table-column label="姓名" prop="nickname" width="100" />
              <el-table-column label="手机号" prop="phone" width="130" />
              <el-table-column label="等级" prop="memberLevel" width="70" />
              <el-table-column label="折扣" width="80">
                <template #default="{ row }">{{ (Number(row.discountRate) * 10).toFixed(1) }} 折</template>
              </el-table-column>
              <el-table-column label="爽约次数" width="86" align="center">
                <template #default="{ row }">
                  <span :style="{ color: (row.noShowCount || 0) > 0 ? '#c74a4a' : '#7a8885', fontWeight: (row.noShowCount || 0) > 0 ? 700 : 400 }">{{ row.noShowCount || 0 }}</span>
                </template>
              </el-table-column>
              <el-table-column label="预订状态" width="150">
                <template #default="{ row }">
                  <el-tag size="small" v-if="row.blacklistUntil && isFuture(row.blacklistUntil)" type="danger">受限至 {{ row.blacklistUntil.slice(5, 16) }}</el-tag>
                  <el-tag size="small" v-else type="success">正常</el-tag>
                </template>
              </el-table-column>
              <el-table-column label="本金余额" prop="principalBalance" width="100" align="right" />
              <el-table-column label="赠送余额" prop="giftBalance" width="100" align="right" />
              <el-table-column label="赠送有效期" prop="giftExpireAt" width="160" />
              <el-table-column label="操作" min-width="270">
                <template #default="{ row }">
                  <el-button size="small" type="primary" @click="openRecharge(row)">充值</el-button>
                  <el-button size="small" @click="openMemberTxns(row)">流水</el-button>
                  <el-button size="small" @click="openCoupon(row)">发券</el-button>
                  <el-button v-if="canManage && ((row.noShowCount || 0) > 0 || (row.blacklistUntil && isFuture(row.blacklistUntil)))"
                    size="small" type="warning" plain @click="resetCredit(row)">解除限制</el-button>
                </template>
              </el-table-column>
            </el-table>
            <AppPager v-model:page="membersPager.page" v-model:size="membersPager.size" :total="membersPager.total" />
          </div>
        </el-tab-pane>

        <!-- ================= 存茶台账 ================= -->
        <el-tab-pane label="存茶台账" name="tea">
          <div class="card">
            <div class="card-title">
              存茶记录
              <span class="flex">
                <span class="muted" style="font-weight:400">共 {{ teaPager.total }} 罐</span>
                <el-button size="small" type="primary" style="background:#14524c" @click="openTeaAdd">新增寄存</el-button>
              </span>
            </div>
            <el-alert v-if="teaReminders.length" type="warning" :closable="false" class="mb12"
              :title="'临期或已过期提醒：' + teaReminders.map(t => t.memberName + ' 的 ' + t.teaName + '（罐号 ' + t.canNo + '，' + (t.daysLeft < 0 ? '已过期 ' + Math.abs(t.daysLeft) + ' 天' : '还剩 ' + t.daysLeft + ' 天') + '）').join('；')" />
            <el-table :data="teaPager.rows" size="small" border>
              <el-table-column label="罐号" prop="canNo" width="80" />
              <el-table-column label="顾客" prop="memberName" width="90" />
              <el-table-column label="茶名" prop="teaName" width="120" />
              <el-table-column label="品类" prop="category" width="90" />
              <el-table-column label="入库(克)" prop="totalGrams" width="90" align="right" />
              <el-table-column label="剩余(克)" prop="remainingGrams" width="90" align="right" />
              <el-table-column label="寄存日期" prop="storageDate" width="110" />
              <el-table-column label="到期日期" prop="expireDate" width="110" />
              <el-table-column label="状态" width="100">
                <template #default="{ row }">
                  <el-tag size="small" v-if="row.status !== 1" type="info">{{ teaStatus(row.status) }}</el-tag>
                  <el-tag size="small" v-else-if="row.daysLeft < 0" type="danger">已过期</el-tag>
                  <el-tag size="small" v-else-if="row.nearExpire" type="warning">临期 {{ row.daysLeft }} 天</el-tag>
                  <el-tag size="small" v-else type="success">在存</el-tag>
                </template>
              </el-table-column>
              <el-table-column label="操作" min-width="360">
                <template #default="{ row }">
                  <el-button size="small" type="primary" :disabled="row.status !== 1 || Number(row.remainingGrams) <= 0" @click="openConsume(row)">取用</el-button>
                  <el-button size="small" :disabled="row.status !== 1" @click="openInventory(row)">盘点</el-button>
                  <el-button size="small" :disabled="row.status === 3 || row.status === 4" @click="openRenew(row)">续存</el-button>
                  <el-button size="small" :disabled="row.status !== 1" @click="doTakeBack(row)">取回</el-button>
                  <el-button size="small" danger plain :disabled="row.status !== 1" @click="openLoss(row)">报损</el-button>
                  <el-button size="small" link type="primary" @click="openTeaUsages(row)">流水</el-button>
                </template>
              </el-table-column>
            </el-table>
            <AppPager v-model:page="teaPager.page" v-model:size="teaPager.size" :total="teaPager.total" />
          </div>
        </el-tab-pane>

        <!-- ================= 店内茶品 ================= -->
        <el-tab-pane label="店内茶品" name="teaStore">
          <div class="card">
            <div class="card-title">店内茶品库存
              <span class="flex">
                <span class="muted" style="font-weight:400">共 {{ storeItemPager.total }} 种</span>
                <el-button size="small" type="primary" style="background:#14524c" @click="openTeaItem()">＋ 新增茶品</el-button>
                <el-button size="small" @click="loadStoreAll">刷新</el-button>
              </span>
            </div>
            <p class="muted" style="margin-top:-4px">店内自营茶叶的实时库存（克）与每份规格，顾客端“选茶”页同步可见；入库、盘点、报损与售出均记录库存流水。</p>
            <el-table :data="storeItemPager.rows" size="small" border empty-text="暂无店内茶品">
              <el-table-column label="编号" prop="teaCode" width="76" />
              <el-table-column label="茶品" prop="teaName" width="120" />
              <el-table-column label="品类" prop="category" width="80" />
              <el-table-column label="每份价格" width="90" align="right">
                <template #default="{ row }">￥{{ Number(row.price).toFixed(2) }}</template>
              </el-table-column>
              <el-table-column label="每份克数" width="86" align="right">
                <template #default="{ row }">{{ Number(row.servingGrams) }} g</template>
              </el-table-column>
              <el-table-column label="店内库存" width="96" align="right">
                <template #default="{ row }"><b>{{ Number(row.stockGrams).toFixed(0) }}</b> 克</template>
              </el-table-column>
              <el-table-column label="可售份数" prop="servings" width="84" align="right" />
              <el-table-column label="库存状态" width="96">
                <template #default="{ row }">
                  <el-tag size="small" round :type="row.stockStatus === 'SOLD_OUT' ? 'danger' : row.stockStatus === 'LOW' ? 'warning' : 'success'">{{ row.stockStatus === 'SOLD_OUT' ? '已售罄' : row.stockStatus === 'LOW' ? '库存紧张' : '充足' }}</el-tag>
                </template>
              </el-table-column>
              <el-table-column label="上架" width="74">
                <template #default="{ row }"><el-tag size="small" :type="row.status === 1 ? 'success' : 'info'">{{ row.status === 1 ? '上架' : '下架' }}</el-tag></template>
              </el-table-column>
              <el-table-column label="操作" min-width="300">
                <template #default="{ row }">
                  <el-button size="small" type="primary" @click="openStockIn(row)">入库</el-button>
                  <el-button size="small" @click="openStockInventory(row)">盘点</el-button>
                  <el-button size="small" @click="openStoreLoss(row)">报损</el-button>
                  <el-button size="small" @click="openTeaItem(row)">编辑</el-button>
                  <el-button size="small" plain :type="row.status === 1 ? 'warning' : 'success'" @click="toggleTeaItem(row)">{{ row.status === 1 ? '下架' : '上架' }}</el-button>
                  <el-button size="small" link type="primary" @click="openStockLogs(row)">流水</el-button>
                </template>
              </el-table-column>
            </el-table>
            <AppPager v-model:page="storeItemPager.page" v-model:size="storeItemPager.size" :total="storeItemPager.total" />
          </div>
          <div class="card">
            <div class="card-title">自助选茶订单
              <span class="flex">
                <el-select v-model="storeOrderFilter" size="small" style="width:118px" @change="storeOrderPager.page = 1">
                  <el-option label="全部状态" value="" />
                  <el-option label="待出茶" :value="1" />
                  <el-option label="已出茶" :value="2" />
                  <el-option label="已取消" :value="3" />
                </el-select>
                <span class="muted" style="font-weight:400">共 {{ storeOrderPager.total }} 单</span>
                <el-button size="small" @click="loadStoreOrders">刷新</el-button>
              </span>
            </div>
            <el-table :data="storeOrderPager.rows" size="small" border empty-text="暂无选茶订单">
              <el-table-column label="订单号" prop="orderNo" min-width="150" />
              <el-table-column label="会员" width="140">
                <template #default="{ row }">{{ row.memberName }}<span class="muted"> {{ row.memberPhone }}</span></template>
              </el-table-column>
              <el-table-column label="茶品" min-width="150">
                <template #default="{ row }">{{ row.itemName }} × {{ row.qty }} 份 <span class="muted">({{ Number(row.grams).toFixed(0) }} 克)</span></template>
              </el-table-column>
              <el-table-column label="金额" width="84" align="right">
                <template #default="{ row }">￥{{ Number(row.totalAmount).toFixed(2) }}</template>
              </el-table-column>
              <el-table-column label="支付" width="76">
                <template #default="{ row }">{{ row.payMethod === 2 ? '余额' : '在线' }}</template>
              </el-table-column>
              <el-table-column label="去向" width="104">
                <template #default="{ row }">{{ row.roomName ? '送至 ' + row.roomName : '到店自取' }}</template>
              </el-table-column>
              <el-table-column label="下单时间" prop="createdAt" width="150" />
              <el-table-column label="状态" width="84">
                <template #default="{ row }"><el-tag size="small" round :type="({ 1: 'warning', 2: 'success', 3: 'info' }[row.status] || 'info')">{{ ({ 1: '待出茶', 2: '已出茶', 3: '已取消' }[row.status] || '—') }}</el-tag></template>
              </el-table-column>
              <el-table-column label="操作" min-width="150">
                <template #default="{ row }">
                  <el-button v-if="row.status === 1" size="small" type="success" @click="serveStoreOrder(row)">出茶</el-button>
                  <el-button v-if="row.status === 1" size="small" danger plain @click="cancelStoreOrder(row)">取消</el-button>
                  <span v-if="row.status !== 1" class="muted">{{ row.remark || '—' }}</span>
                </template>
              </el-table-column>
            </el-table>
            <AppPager v-model:page="storeOrderPager.page" v-model:size="storeOrderPager.size" :total="storeOrderPager.total" />
          </div>
        </el-tab-pane>

        <!-- ================= 统计报表 ================= -->
        <el-tab-pane label="统计报表" name="stats">
          <div class="card">
            <div class="card-title">
              营业统计
              <span class="flex">
                <el-date-picker v-model="statRange" type="daterange" value-format="YYYY-MM-DD" range-separator="至" start-placeholder="开始日期" end-placeholder="结束日期" style="width:260px" />
                <el-button size="small" type="primary" style="background:#14524c" @click="loadStats">查询</el-button>
              </span>
            </div>
            <div class="stat-grid" v-if="stats">
              <div class="stat-box"><div class="label">营业收入（元）</div><div class="value">{{ stats.totalRevenue }}</div></div>
              <div class="stat-box"><div class="label">结算订单数</div><div class="value">{{ stats.orderCount }}</div></div>
              <div class="stat-box"><div class="label">客单价（元）</div><div class="value">{{ stats.avgTicket }}</div></div>
              <div class="stat-box"><div class="label">储值消耗（元）</div><div class="value">{{ stats.storedValueConsumed }}</div></div>
              <div class="stat-box"><div class="label">会员复购率</div><div class="value">{{ stats.repurchaseRate }}%</div></div>
              <div class="stat-box"><div class="label">会员总数</div><div class="value">{{ stats.memberCount }}</div></div>
            </div>
          </div>
          <div class="card">
            <div class="card-title">每日营收（元）</div>
            <div ref="chartDaily" class="chart"></div>
          </div>
          <div class="card">
            <div class="card-title">包厢利用率（%）</div>
            <div ref="chartRoom" class="chart"></div>
          </div>
          <div class="card">
            <div class="card-title">分时段热度（开台次数）</div>
            <div ref="chartHour" class="chart"></div>
          </div>
          <div class="card" v-if="canManage">
            <div class="card-title">操作日志
              <span class="flex">
                <span class="muted" style="font-weight:400">共 {{ logsPager.total }} 条</span>
                <el-button size="small" @click="loadLogs">刷新</el-button>
              </span>
            </div>
            <el-table :data="logsPager.rows" size="small" border empty-text="暂无日志">
              <el-table-column label="时间" prop="createdAt" width="150" />
              <el-table-column label="操作人" width="160">
                <template #default="{ row }">{{ row.operatorRole }} #{{ row.operatorId }}</template>
              </el-table-column>
              <el-table-column label="操作" prop="operationType" width="150" />
              <el-table-column label="对象" width="140">
                <template #default="{ row }">{{ row.targetType }} {{ row.targetId }}</template>
              </el-table-column>
              <el-table-column label="详情" prop="detail" min-width="300" />
            </el-table>
            <AppPager v-model:page="logsPager.page" v-model:size="logsPager.size" :total="logsPager.total" />
          </div>
          <div class="card" v-if="canManage">
            <div class="card-title">消息审核记录
              <span class="flex">
                <span class="muted" style="font-weight:400">共 {{ auditPager.total }} 条（违背公序良俗被拦截、未发送的消息）</span>
                <el-button size="small" @click="loadAudits">刷新</el-button>
              </span>
            </div>
            <el-table :data="auditPager.rows" size="small" border empty-text="暂无审核拦截记录">
              <el-table-column label="时间" prop="createdAt" width="150" />
              <el-table-column label="发送人" width="150">
                <template #default="{ row }">{{ row.senderName || '—' }}<span class="muted">（{{ row.senderType === 'MEMBER' ? '顾客' : '员工' }}）</span></template>
              </el-table-column>
              <el-table-column label="违规类别" width="100">
                <template #default="{ row }"><el-tag size="small" type="warning" round>{{ row.category }}</el-tag></template>
              </el-table-column>
              <el-table-column label="命中词" prop="matchedTerm" width="110" />
              <el-table-column label="消息内容" prop="content" min-width="220" show-overflow-tooltip />
              <el-table-column label="处理结果" min-width="210" show-overflow-tooltip>
                <template #default="{ row }">{{ row.warning }}</template>
              </el-table-column>
            </el-table>
            <AppPager v-model:page="auditPager.page" v-model:size="auditPager.size" :total="auditPager.total" />
          </div>
        </el-tab-pane>

        <el-tab-pane v-if="canManage" label="员工管理" name="staff">
          <div class="card">
            <div class="card-title">员工账号
              <span class="flex">
                <span class="muted" style="font-weight:400">共 {{ staffPager.total }} 人</span>
                <el-button size="small" type="primary" style="background:#14524c" @click="openStaffDialog">＋ 新增员工</el-button>
                <el-button size="small" @click="loadStaff">刷新</el-button>
              </span>
            </div>
            <p class="muted" style="margin-top:-4px">员工分为店长、店员、客服三类：店长可管理包厢价格、运营规则与员工；客服登录后直接进入消息中心，接待顾客咨询。</p>
            <el-table :data="staffPager.rows" size="small" border empty-text="暂无员工">
              <el-table-column label="登录账号" prop="username" width="130" />
              <el-table-column label="姓名" width="220">
                <template #default="{ row }">{{ staffDisplayName(row) }}</template>
              </el-table-column>
              <el-table-column label="类别" width="100">
                <template #default="{ row }">
                  <el-tag size="small" round :type="roleTag(row.role)">{{ roleLabel(row.role) }}</el-tag>
                </template>
              </el-table-column>
              <el-table-column label="手机号" prop="phone" width="140" />
              <el-table-column label="状态" width="90">
                <template #default="{ row }">
                  <el-tag size="small" round :type="row.status === 1 ? 'success' : 'info'">{{ row.status === 1 ? '启用' : '停用' }}</el-tag>
                </template>
              </el-table-column>
              <el-table-column label="操作" min-width="210">
                <template #default="{ row }">
                  <el-button v-if="row.id !== currentStaffId" size="small" round :type="row.status === 1 ? 'danger' : 'success'" plain @click="toggleStaff(row)">{{ row.status === 1 ? '停用' : '启用' }}</el-button>
                  <el-button v-if="row.id !== currentStaffId" size="small" round plain @click="resetStaffPassword(row)">重置密码</el-button>
                  <span v-else class="muted">当前账号</span>
                </template>
              </el-table-column>
            </el-table>
            <AppPager v-model:page="staffPager.page" v-model:size="staffPager.size" :total="staffPager.total" />
            <p class="muted mt8">员工登录密码请妥善保管并定期更换；如员工忘记密码，可由店长在此为其重置（重置后该员工全部旧登录会话失效）。</p>
          </div>
        </el-tab-pane>
      </el-tabs>
    </div>

    <!-- 核销弹窗 -->
    <el-dialog v-model="checkinVisible" title="核销开台" width="430px">
      <p class="muted">订厢单：{{ currentBooking?.bookingNo }} ｜ 顾客：{{ currentBooking?.memberName }} ｜ 包厢：{{ currentBooking?.roomName }}</p>
      <el-form label-width="90px" class="mt12">
        <el-form-item label="核销时间"><DateTimeField v-model="checkinTime" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="checkinVisible = false">取消</el-button>
        <el-button type="primary" style="background:#14524c" @click="doCheckin">确认核销并开台</el-button>
      </template>
    </el-dialog>

    <!-- 续时弹窗 -->
    <el-dialog v-model="extendVisible" title="续时" width="450px">
      <div v-if="extendInfo">
        <p>当前预计释放：<b>{{ extendInfo.expectedReleaseTime }}</b></p>
        <p class="muted">后续预订：{{ extendInfo.nextConflictTime || '无' }}，最多还可续 <b>{{ extendInfo.maxExtendMinutes }}</b> 分钟。</p>
        <el-form label-width="90px" class="mt12">
          <el-form-item label="续时时长">
            <el-select v-model="extendMinutes" style="width:100%">
              <el-option label="30 分钟" :value="30" />
              <el-option label="60 分钟" :value="60" />
              <el-option label="90 分钟" :value="90" />
              <el-option label="120 分钟" :value="120" />
            </el-select>
          </el-form-item>
        </el-form>
        <p class="muted">续时费用将并入最终账单，按实际使用时段规则计算。</p>
      </div>
      <template #footer>
        <el-button @click="extendVisible = false">取消</el-button>
        <el-button type="primary" style="background:#14524c" @click="doExtend">确认续时</el-button>
      </template>
    </el-dialog>

    <!-- 换厢弹窗 -->
    <el-dialog v-model="changeVisible" title="换厢" width="450px">
      <p class="muted">当前包厢：{{ changeSession?.roomName }}，预计释放：{{ changeSession?.expectedReleaseTime }}</p>
      <el-form label-width="90px" class="mt12">
        <el-form-item label="目标包厢">
          <el-select v-model="changeForm.targetRoomId" placeholder="请选择目标包厢" style="width:100%">
            <el-option v-for="r in rooms.filter(x => x.id !== changeSession?.roomId && x.status !== 3)" :key="r.id"
              :label="r.roomName + '（' + r.roomType + ' ' + r.capacity + '人）'" :value="r.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="切换时间">
          <DateTimeField v-model="changeForm.switchTime" />
        </el-form-item>
      </el-form>
      <p class="muted">换厢前的已用时长与费用将结转到新包厢账单，不重复计费；切换时间建议为 30 分钟整数倍。</p>
      <template #footer>
        <el-button @click="changeVisible = false">取消</el-button>
        <el-button type="primary" style="background:#14524c" @click="doChangeRoom">确认换厢</el-button>
      </template>
    </el-dialog>

    <!-- 退厢结算弹窗 -->
    <el-dialog v-model="checkoutVisible" title="退厢结算" width="450px">
      <p class="muted">顾客：{{ checkoutSession?.memberName }} ｜ 包厢：{{ checkoutSession?.roomName }} ｜ 核销：{{ checkoutSession?.checkinTime }}</p>
      <el-form label-width="90px" class="mt12">
        <el-form-item label="退厢时间"><DateTimeField v-model="checkoutForm.endTime" /></el-form-item>
        <el-form-item label="支付方式">
          <el-radio-group v-model="checkoutForm.payMethod">
            <el-radio value="WALLET">储值账户（先扣赠送）</el-radio>
            <el-radio value="ONLINE">在线支付（模拟）</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="优惠券">
          <el-select v-model="checkoutForm.couponId" clearable placeholder="不使用优惠券" style="width:100%">
            <el-option v-for="c in checkoutCoupons" :key="c.id" :label="couponLabel(c)" :value="c.id" />
          </el-select>
        </el-form-item>
        <template v-if="canManage">
          <el-form-item label="店长减免"><el-input v-model="checkoutForm.manualDiscount" placeholder="减免金额（元），可不填" /></el-form-item>
          <el-form-item label="减免原因"><el-input v-model="checkoutForm.adjustReason" placeholder="人工减免时必填" /></el-form-item>
        </template>
      </el-form>
      <div class="est-box" v-if="checkoutEst">
        <div class="est-main"><span>按该退厢时间预估应付</span><b>￥{{ money(checkoutEst.payableAmount) }}</b></div>
        <div class="est-sub">已用 {{ checkoutEst.elapsedMinutes }} 分钟（当前包厢计费 {{ checkoutEst.billingMinutes }} 分钟<template v-if="Number(checkoutEst.overtimeMinutes) > 0"> · 超时 {{ checkoutEst.overtimeMinutes }} 分钟</template>）</div>
        <div class="est-segs"><span v-for="(seg, i) in checkoutEst.segments" :key="i" class="seg-chip">{{ segType(seg.segmentType) }} {{ seg.durationMinutes }}分 ￥{{ money(seg.amount) }}</span></div>
        <div class="est-sub">原价 ￥{{ money(checkoutEst.originalAmount) }}<template v-if="Number(checkoutEst.memberDiscount) > 0"> · 会员优惠 -￥{{ money(checkoutEst.memberDiscount) }}</template>；未含优惠券与店长减免，预付款 ￥{{ money(checkoutEst.prepaidAmount) }} 可抵扣，以最终结算为准</div>
      </div>
      <p class="muted">结算后将生成带明细的账单，并自动释放包厢与后续时段。</p>
      <template #footer>
        <el-button @click="checkoutVisible = false">取消</el-button>
        <el-button type="warning" @click="doCheckout">确认退厢并结算</el-button>
      </template>
    </el-dialog>

    <!-- 包厢编辑 -->
    <el-dialog v-model="roomVisible" :title="roomForm.id ? '编辑包厢' : '新增包厢'" width="480px">
      <el-form label-width="80px">
        <el-form-item label="编号"><el-input v-model="roomForm.roomNo" /></el-form-item>
        <el-form-item label="名称"><el-input v-model="roomForm.roomName" /></el-form-item>
        <el-form-item label="类型"><el-input v-model="roomForm.roomType" /></el-form-item>
        <el-form-item label="容量"><el-input-number v-model="roomForm.capacity" :min="1" :max="50" /></el-form-item>
        <el-form-item label="设备"><el-input v-model="roomForm.equipment" /></el-form-item>
        <el-form-item label="备注"><el-input v-model="roomForm.remark" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="roomVisible = false">取消</el-button>
        <el-button type="primary" style="background:#14524c" :disabled="!canManage" @click="saveRoom">保存</el-button>
      </template>
    </el-dialog>

    <!-- 价格规则 -->
    <el-dialog v-model="priceVisible" :title="'价格规则 · ' + (priceRoom?.roomName || '')" width="760px">
      <div v-if="priceData">
        <h4 class="sub-title">分时单价规则（按星期类型与时段）</h4>
        <el-table :data="priceData.allRules" size="small" border>
          <el-table-column label="星期类型" width="90">
            <template #default="{ row }">{{ dayTypeName(row.dayType) }}</template>
          </el-table-column>
          <el-table-column label="时段类型" width="80">
            <template #default="{ row }">{{ row.periodType === 1 ? '闲时' : '忙时' }}</template>
          </el-table-column>
          <el-table-column label="开始">
            <template #default="{ row }">{{ row.startTime }}</template>
          </el-table-column>
          <el-table-column label="结束">
            <template #default="{ row }">{{ row.endTime }}</template>
          </el-table-column>
          <el-table-column label="单价(元/时)" prop="unitPrice" align="right" />
          <el-table-column label="操作" width="80">
            <template #default="{ row }"><el-button size="small" danger link :disabled="!canManage" @click="deleteRule(row)">删除</el-button></template>
          </el-table-column>
        </el-table>
        <div class="flex mt12" v-if="canManage">
          <el-select v-model="ruleForm.dayType" style="width:110px">
            <el-option label="工作日" :value="1" /><el-option label="周末" :value="2" />
          </el-select>
          <el-select v-model="ruleForm.periodType" style="width:90px">
            <el-option label="闲时" :value="1" /><el-option label="忙时" :value="2" />
          </el-select>
          <el-input v-model="ruleForm.startTime" placeholder="HH:mm" style="width:90px" />
          <span>至</span>
          <el-input v-model="ruleForm.endTime" placeholder="HH:mm" style="width:90px" />
          <el-input v-model="ruleForm.unitPrice" placeholder="元/时" style="width:90px" />
          <el-button type="primary" style="background:#14524c" @click="addRule">添加规则</el-button>
          <span class="muted">跨零点时段可写成 23:00 至 08:00</span>
        </div>

        <h4 class="sub-title mt12">包段、阶梯与起步价</h4>
        <el-form v-if="priceData.packageRule" :model="priceData.packageRule" label-width="110px" size="small">
          <div class="flex">
            <el-form-item label="包段时长(小时)"><el-input v-model="priceData.packageRule.packageHours" style="width:90px" /></el-form-item>
            <el-form-item label="包段价(元)"><el-input v-model="priceData.packageRule.packagePrice" style="width:100px" /></el-form-item>
            <el-form-item label="阶梯单位(分)"><el-input v-model="priceData.packageRule.stepMinutes" style="width:80px" /></el-form-item>
            <el-form-item label="阶梯价(元)"><el-input v-model="priceData.packageRule.stepPrice" style="width:90px" /></el-form-item>
            <el-form-item label="起步价(元)"><el-input v-model="priceData.packageRule.startPrice" style="width:90px" /></el-form-item>
            <el-form-item label="最低消费(元)"><el-input v-model="priceData.packageRule.minSpend" style="width:100px" /></el-form-item>
            <el-button type="primary" size="small" style="background:#14524c;margin-left:6px" :disabled="!canManage" @click="savePackage">保存</el-button>
          </div>
        </el-form>
        <p class="muted">说明：未勾选包段时按分时单价逐段计价；勾选包段且包厢存在包段规则时，包段优先抵扣，超出部分按阶梯加收，最后与起步价、最低消费取高。</p>
      </div>
    </el-dialog>

    <!-- 充值 -->
    <el-dialog v-model="rechargeVisible" title="会员储值充值" width="420px">
      <p class="muted">会员：{{ rechargeMember?.nickname }}（当前本金 {{ rechargeMember?.principalBalance }} 元，赠送 {{ rechargeMember?.giftBalance }} 元）</p>
      <el-form label-width="100px" class="mt12">
        <el-form-item label="充值本金"><el-input v-model="rechargeForm.amount" placeholder="如 500" /></el-form-item>
        <el-form-item label="赠送金额"><el-input v-model="rechargeForm.giftAmount" placeholder="如 50" /></el-form-item>
        <el-form-item label="赠送有效期"><el-input-number v-model="rechargeForm.giftMonths" :min="1" :max="36" /> 个月</el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="rechargeVisible = false">取消</el-button>
        <el-button type="primary" style="background:#14524c" @click="doRecharge">确认充值</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="txnVisible" :title="'储值流水 · ' + (txnMember?.nickname || '')" width="760px">
      <el-table :data="txnList" size="small" border>
        <el-table-column label="时间" prop="createdAt" width="150" />
        <el-table-column label="类型" width="80">
          <template #default="{ row }">{{ txnTypeName(row.txnType) }}</template>
        </el-table-column>
        <el-table-column label="本金变动" prop="amount" width="90" align="right" />
        <el-table-column label="赠送变动" prop="giftAmount" width="90" align="right" />
        <el-table-column label="本金余额" prop="principalAfter" width="90" align="right" />
        <el-table-column label="赠送余额" prop="giftAfter" width="90" align="right" />
        <el-table-column label="备注" prop="remark" min-width="160" />
      </el-table>
    </el-dialog>

    <!-- 存茶新增 -->
    <el-dialog v-model="teaAddVisible" title="新增存茶寄存" width="480px">
      <el-form label-width="90px">
        <el-form-item label="顾客">
          <el-select v-model="teaAddForm.memberId" placeholder="选择会员" style="width:100%">
            <el-option v-for="m in members" :key="m.id" :label="m.nickname + '（' + m.phone + '）'" :value="m.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="茶名"><el-input v-model="teaAddForm.teaName" placeholder="如 武夷肉桂" /></el-form-item>
        <el-form-item label="品类"><el-input v-model="teaAddForm.category" placeholder="如 乌龙茶" /></el-form-item>
        <el-form-item label="入库重量"><el-input v-model="teaAddForm.totalGrams" placeholder="克" /></el-form-item>
        <el-form-item label="寄存日期"><el-date-picker v-model="teaAddForm.storageDate" type="date" value-format="YYYY-MM-DD" style="width:100%" /></el-form-item>
        <el-form-item label="保质期天数"><el-input-number v-model="teaAddForm.shelfLifeDays" :min="1" :max="3650" /></el-form-item>
        <el-form-item label="备注"><el-input v-model="teaAddForm.remark" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="teaAddVisible = false">取消</el-button>
        <el-button type="primary" style="background:#14524c" @click="doTeaAdd">确认寄存</el-button>
      </template>
    </el-dialog>

    <!-- 存茶取用 -->
    <el-dialog v-model="consumeVisible" title="存茶取用登记" width="430px">
      <p class="muted">{{ consumeTarget?.canNo }} 罐 · {{ consumeTarget?.memberName }} · {{ consumeTarget?.teaName }}，剩余 {{ consumeTarget?.remainingGrams }} 克</p>
      <el-form label-width="90px" class="mt12">
        <el-form-item label="取用克数"><el-input v-model="consumeForm.grams" placeholder="如 8" /></el-form-item>
        <el-form-item label="备注"><el-input v-model="consumeForm.remark" placeholder="如 包厢品饮" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="consumeVisible = false">取消</el-button>
        <el-button type="primary" style="background:#14524c" @click="doConsume">确认取用</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="usagesVisible" :title="'取用流水 · ' + (usageTarget?.teaName || '')" width="700px">
      <el-table :data="usageList" size="small" border>
        <el-table-column label="时间" prop="usedAt" width="150" />
        <el-table-column label="取用克数" prop="grams" width="90" align="right" />
        <el-table-column label="经办人" prop="operatorName" width="100" />
        <el-table-column label="备注" prop="remark" min-width="160" />
      </el-table>
    </el-dialog>

    <!-- 改约 -->
    <el-dialog v-model="rescheduleVisible" title="改约" width="470px">
      <p class="muted">原订单：{{ rescheduleRow?.bookingNo }} ｜ {{ rescheduleRow?.roomName }} ｜ {{ rescheduleRow?.startTime }} ~ {{ rescheduleRow?.endTime }}</p>
      <el-form label-width="90px" class="mt12">
        <el-form-item label="改约包厢">
          <el-select v-model="rescheduleForm.roomId" style="width:100%">
            <el-option v-for="r in rooms" :key="r.id" :label="r.roomName + '（' + r.roomType + '）'" :value="r.id" :disabled="r.status === 3" />
          </el-select>
        </el-form-item>
        <el-form-item label="新时段">
          <DateTimeRange v-model="rescheduleForm.range" />
        </el-form-item>
      </el-form>
      <p class="muted">改约后按新时段重新计价：金额增加需补差支付，金额减少自动退差；已核销订单不可改约。</p>
      <template #footer>
        <el-button @click="rescheduleVisible = false">取消</el-button>
        <el-button type="primary" style="background:#14524c" @click="doReschedule">确认改约</el-button>
      </template>
    </el-dialog>

    <!-- 发放优惠券 -->
    <el-dialog v-model="couponVisible" :title="'发放优惠券 · ' + (couponMember?.nickname || '')" width="450px">
      <el-form label-width="100px">
        <el-form-item label="券名称"><el-input v-model="couponForm.couponName" placeholder="如 满200减30" /></el-form-item>
        <el-form-item label="类型">
          <el-radio-group v-model="couponForm.discountType">
            <el-radio :value="1">满减</el-radio><el-radio :value="2">折扣</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item :label="couponForm.discountType === 1 ? '满减金额(元)' : '折扣率'">
          <el-input v-model="couponForm.faceValue" :placeholder="couponForm.discountType === 1 ? '如 30' : '如 0.9（九折）'" />
        </el-form-item>
        <el-form-item label="使用门槛(元)"><el-input v-model="couponForm.minAmount" placeholder="0 表示无门槛" /></el-form-item>
        <el-form-item label="有效期(天)"><el-input-number v-model="couponForm.validDays" :min="1" :max="365" /></el-form-item>
      </el-form>
      <p class="muted">门槛按账单原价判断；满减券面额为抵扣金额，折扣券折扣值介于 0~1（0.9 表示九折）。</p>
      <template #footer>
        <el-button @click="couponVisible = false">取消</el-button>
        <el-button type="primary" style="background:#14524c" @click="doIssueCoupon">确认发放</el-button>
      </template>
    </el-dialog>

    <!-- 存茶续存 / 盘点 / 报损 -->
    <el-dialog v-model="renewVisible" title="存茶续存" width="410px">
      <p class="muted">{{ renewTarget?.canNo }} 罐 · {{ renewTarget?.teaName }}，当前到期日 {{ renewTarget?.expireDate }}</p>
      <el-form label-width="90px" class="mt12">
        <el-form-item label="续存天数"><el-input-number v-model="renewDays" :min="1" :max="3650" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="renewVisible = false">取消</el-button>
        <el-button type="primary" style="background:#14524c" @click="doRenew">确认续存</el-button>
      </template>
    </el-dialog>
    <el-dialog v-model="inventoryVisible" title="存茶盘点" width="430px">
      <p class="muted">{{ inventoryTarget?.canNo }} 罐 · {{ inventoryTarget?.teaName }}，账面剩余 {{ inventoryTarget?.remainingGrams }} 克</p>
      <el-form label-width="90px" class="mt12">
        <el-form-item label="实盘克数"><el-input v-model="inventoryForm.actualGrams" /></el-form-item>
        <el-form-item label="备注"><el-input v-model="inventoryForm.remark" placeholder="选填" /></el-form-item>
      </el-form>
      <p class="muted">系统将按“账面 − 实盘”生成一条调整流水，使台账剩余量与实物一致。</p>
      <template #footer>
        <el-button @click="inventoryVisible = false">取消</el-button>
        <el-button type="primary" style="background:#14524c" @click="doInventory">确认盘点</el-button>
      </template>
    </el-dialog>
    <el-dialog v-model="lossVisible" title="存茶报损" width="430px">
      <p class="muted">{{ lossTarget?.canNo }} 罐 · {{ lossTarget?.teaName }}，当前剩余 {{ lossTarget?.remainingGrams }} 克</p>
      <el-form label-width="90px" class="mt12">
        <el-form-item label="报损克数"><el-input v-model="lossForm.grams" placeholder="不填默认全部剩余" /></el-form-item>
        <el-form-item label="报损原因"><el-input v-model="lossForm.remark" placeholder="如受潮、打翻" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="lossVisible = false">取消</el-button>
        <el-button type="warning" @click="doLoss">确认报损</el-button>
      </template>
    </el-dialog>

    <!-- 新增员工 -->
    <el-dialog v-model="staffVisible" title="新增员工" width="460px">
      <el-form label-width="88px">
        <el-form-item label="员工类别">
          <el-radio-group v-model="staffForm.role">
            <el-radio-button value="CLERK">店员</el-radio-button>
            <el-radio-button value="CUSTOMER_SERVICE">客服</el-radio-button>
            <el-radio-button value="STORE_MANAGER">店长</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="登录账号"><el-input v-model="staffForm.username" placeholder="3~30 位字母、数字或下划线" /></el-form-item>
        <el-form-item label="员工姓名"><el-input v-model="staffForm.staffName" placeholder="如：客服小林" /></el-form-item>
        <el-form-item label="手机号"><el-input v-model="staffForm.phone" :placeholder="staffForm.role === 'CUSTOMER_SERVICE' ? '客服必填，显示在姓名后' : '选填'" /></el-form-item>
        <el-form-item label="初始密码"><el-input v-model="staffForm.password" placeholder="默认 123456（6~20 位）" /></el-form-item>
      </el-form>
      <p class="muted">客服账号登录后会直接进入消息中心，可接待顾客咨询，并与顾客/店员发起会话；客服姓名后会显示联系电话。</p>
      <template #footer>
        <el-button @click="staffVisible = false">取消</el-button>
        <el-button type="primary" style="background:#14524c" @click="saveStaff">保存</el-button>
      </template>
    </el-dialog>

    <!-- 店内茶品：新增/编辑 -->
    <el-dialog v-model="teaItemVisible" :title="teaItemEditing ? '编辑茶品' : '新增茶品'" width="480px" align-center>
      <el-form label-width="96px">
        <el-form-item label="茶品名称"><el-input v-model="teaItemForm.teaName" maxlength="50" placeholder="如：西湖龙井" /></el-form-item>
        <el-form-item label="品类">
          <el-select v-model="teaItemForm.category" filterable allow-create default-first-option style="width:100%">
            <el-option v-for="c in storeTeaCategories" :key="c" :label="c" :value="c" />
          </el-select>
        </el-form-item>
        <el-form-item label="每份价格(元)"><el-input-number v-model="teaItemForm.price" :min="0.01" :max="9999" :precision="2" :step="1" controls-position="right" style="width:160px" /></el-form-item>
        <el-form-item label="每份克数"><el-input-number v-model="teaItemForm.servingGrams" :min="1" :max="100" :precision="1" :step="1" controls-position="right" style="width:160px" /></el-form-item>
        <el-form-item label="初始库存(克)" v-if="!teaItemEditing"><el-input-number v-model="teaItemForm.stockGrams" :min="0" :max="50000" :precision="0" :step="50" controls-position="right" style="width:160px" /></el-form-item>
        <el-form-item label="描述"><el-input v-model="teaItemForm.description" type="textarea" :rows="2" maxlength="200" placeholder="口感、产地等简介（选填）" /></el-form-item>
        <el-form-item label="排序"><el-input-number v-model="teaItemForm.sortNo" :min="0" :max="999" controls-position="right" style="width:120px" /></el-form-item>
      </el-form>
      <p class="muted" v-if="teaItemEditing">库存数量请在列表中通过“入库 / 盘点 / 报损”调整，以便记录库存流水。</p>
      <template #footer>
        <el-button @click="teaItemVisible = false">取消</el-button>
        <el-button type="primary" style="background:#14524c" @click="saveTeaItem">保存</el-button>
      </template>
    </el-dialog>

    <!-- 店内茶品：入库 -->
    <el-dialog v-model="stockInVisible" :title="'入库 · ' + (stockInTarget?.teaName || '')" width="420px" align-center>
      <el-form label-width="92px">
        <el-form-item label="当前库存"><b>{{ Number(stockInTarget?.stockGrams || 0).toFixed(2) }} 克</b><span class="muted" style="margin-left:8px">约 {{ stockInTarget?.servings || 0 }} 份</span></el-form-item>
        <el-form-item label="入库克数"><el-input-number v-model="stockInForm.grams" :min="1" :max="50000" :precision="0" :step="50" controls-position="right" style="width:170px" /></el-form-item>
        <el-form-item label="备注"><el-input v-model="stockInForm.remark" maxlength="100" placeholder="选填，如：采购入库" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="stockInVisible = false">取消</el-button>
        <el-button type="primary" style="background:#14524c" @click="doStockIn">确认入库</el-button>
      </template>
    </el-dialog>

    <!-- 店内茶品：盘点 -->
    <el-dialog v-model="invVisible" :title="'库存盘点 · ' + (invTarget?.teaName || '')" width="420px" align-center>
      <el-form label-width="92px">
        <el-form-item label="账面库存"><b>{{ Number(invTarget?.stockGrams || 0).toFixed(2) }} 克</b></el-form-item>
        <el-form-item label="实盘克数"><el-input-number v-model="invForm.actualGrams" :min="0" :max="50000" :precision="0" :step="10" controls-position="right" style="width:170px" /></el-form-item>
        <el-form-item label="备注"><el-input v-model="invForm.remark" maxlength="100" placeholder="选填，如：月度盘点" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="invVisible = false">取消</el-button>
        <el-button type="primary" style="background:#14524c" @click="doStockInventory">确认盘点</el-button>
      </template>
    </el-dialog>

    <!-- 店内茶品：报损 -->
    <el-dialog v-model="storeLossVisible" :title="'报损 · ' + (storeLossTarget?.teaName || '')" width="420px" align-center>
      <el-form label-width="92px">
        <el-form-item label="当前库存"><b>{{ Number(storeLossTarget?.stockGrams || 0).toFixed(2) }} 克</b></el-form-item>
        <el-form-item label="报损克数"><el-input-number v-model="storeLossForm.grams" :min="1" :max="50000" :precision="0" :step="5" controls-position="right" style="width:170px" /></el-form-item>
        <el-form-item label="备注"><el-input v-model="storeLossForm.remark" maxlength="100" placeholder="选填，如：受潮、破损" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="storeLossVisible = false">取消</el-button>
        <el-button type="danger" @click="doStoreLoss">确认报损</el-button>
      </template>
    </el-dialog>

    <!-- 店内茶品：库存流水 -->
    <el-dialog v-model="storeLogsVisible" :title="'库存流水 · ' + (storeLogsTarget?.teaName || '')" width="760px" align-center>
      <el-table :data="storeTeaLogs" size="small" border empty-text="暂无库存流水" max-height="420">
        <el-table-column label="时间" prop="createdAt" width="150" />
        <el-table-column label="类型" width="86">
          <template #default="{ row }"><el-tag size="small" round :type="({ 1: 'success', 2: 'primary', 3: 'danger', 4: 'warning', 5: 'info' }[row.changeType] || 'info')">{{ stockLogType(row.changeType) }}</el-tag></template>
        </el-table-column>
        <el-table-column label="变动(克)" width="90" align="right">
          <template #default="{ row }"><span :style="{ color: Number(row.changeGrams) < 0 ? '#c74a4a' : '#1f8a5c', fontWeight: 700 }">{{ Number(row.changeGrams) > 0 ? '+' : '' }}{{ Number(row.changeGrams).toFixed(2) }}</span></template>
        </el-table-column>
        <el-table-column label="变动前" width="86" align="right"><template #default="{ row }">{{ Number(row.beforeGrams).toFixed(2) }}</template></el-table-column>
        <el-table-column label="变动后" width="86" align="right"><template #default="{ row }">{{ Number(row.afterGrams).toFixed(2) }}</template></el-table-column>
        <el-table-column label="操作人" width="110" prop="operatorName" />
        <el-table-column label="备注" prop="remark" min-width="160" />
      </el-table>
    </el-dialog>

    <ChangePasswordDialog v-model="changePwdVisible" />
    <BillDialog v-model="billVisible" :bill="currentBill" />
  </div>
</template>

<script setup>
import { reactive, ref, computed, nextTick, onBeforeUnmount, watch } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import * as echarts from 'echarts'
import api from '../api'
import BillDialog from '../components/BillDialog.vue'
import NotificationBell from '../components/NotificationBell.vue'
import DateTimeRange from '../components/DateTimeRange.vue'
import DateTimeField from '../components/DateTimeField.vue'
import DaySlotFilter from '../components/DaySlotFilter.vue'
import AppPager from '../components/AppPager.vue'
import ChangePasswordDialog from '../components/ChangePasswordDialog.vue'
import { usePager } from '../utils/usePager'

const router = useRouter()
const route = useRoute()
const userName = localStorage.getItem('tea_name') || ''
const role = localStorage.getItem('tea_role') || ''
const roleName = role === 'STORE_MANAGER' ? '店长' : role === 'CUSTOMER_SERVICE' ? '客服' : '店员'
const canManage = role === 'STORE_MANAGER'
const currentStaffId = Number(localStorage.getItem('tea_user_id') || 0)
const roleLabel = r => ({ STORE_MANAGER: '店长', CLERK: '店员', CUSTOMER_SERVICE: '客服' }[r] || r)
const roleTag = r => ({ STORE_MANAGER: 'warning', CLERK: 'info', CUSTOMER_SERVICE: 'success' }[r] || 'info')
const staffDisplayName = row => row.role === 'CUSTOMER_SERVICE' && row.phone ? `${row.staffName}（${row.phone}）` : row.staffName
const changePwdVisible = ref(false)
const storeStatus = ref({ open: true, resting: false, reason: '' })
async function loadStoreStatus() {
  try { storeStatus.value = await api.get('/store/status', { silent: true }) } catch (e) {}
}
async function toggleStoreRest() {
  try {
    if (storeStatus.value.resting) {
      await ElMessageBox.confirm('恢复营业后，顾客可继续预订包厢。', '恢复营业', {
        type: 'success', confirmButtonText: '确认恢复营业', cancelButtonText: '取消'
      })
      storeStatus.value = await api.put('/store/status', { resting: false })
      ElMessage.success('店铺已恢复营业')
    } else {
      const { value } = await ElMessageBox.prompt('店铺将暂停新预订、改约与开台，已有订单和在用计时不受影响。可填写休息原因（选填）。', '店铺休息', {
        confirmButtonText: '确认休息', cancelButtonText: '取消', inputPlaceholder: '选填：如设备检修、临时有事', type: 'warning'
      })
      storeStatus.value = await api.put('/store/status', { resting: true, reason: (value || '').trim() })
      ElMessage.success('店铺已进入休息状态')
    }
  } catch (e) { /* 取消操作不提示；接口错误由 api 拦截器处理 */ }
}

const initTab = String(route.query.tab || 'ops')
const tab = ref(['ops', 'rooms', 'members', 'tea', 'teaStore', 'stats', 'staff'].includes(initTab) && (initTab !== 'staff' || canManage) ? initTab : 'ops')
const rooms = ref([]), members = ref([]), bookings = ref([]), sessions = ref([]), bills = ref([]), teaList = ref([])
const staffList = ref([]), staffVisible = ref(false)
const storeTeaItems = ref([]), storeTeaOrders = ref([]), storeTeaLogs = ref([])
const configs = ref([])
const nowStr = (offset = 0) => {
  const d = new Date(Date.now() + offset * 60000)
  const p = n => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:00`
}
const defaultTimes = [new Date(2000, 0, 1, 14, 0, 0), new Date(2000, 0, 1, 16, 0, 0)]

async function loadBase() {
  try {
    const [r, m, b, s, bl, tea] = await Promise.all([
      api.get('/rooms'), api.get('/members'), api.get('/bookings'), api.get('/sessions/active'), api.get('/bills'), api.get('/tea')
    ])
    rooms.value = r; members.value = m; bookings.value = b; sessions.value = s; bills.value = bl; teaList.value = tea
    loadSessionEstimates()
  } catch (e) { /* handled */ }
}
loadBase()
loadStoreStatus()
if (tab.value === 'stats') nextTick(loadStats)
if (tab.value === 'rooms' && canManage) loadConfigs()
if (tab.value === 'staff' && canManage) loadStaff()
if (tab.value === 'teaStore') loadStoreAll()

// ---- 包厢状态自动刷新：间隔 3 秒 ----
// 采用「上一次完成后延迟下一次」的非叠加方式：同一时刻最多 1 个请求在途，不会堆积请求。
// 3 秒间隔兼顾实时性与服务器/数据库负载（原先 1ms 高频轮询会产生每秒数百次请求，现实部署不可持续）。
// 仅在「运营台」标签页且页面可见时轮询，离开标签页或切到后台自动暂停；数据无变化时不触发重新渲染。
const ROOM_STATUS_POLL_MS = 3000
let roomPollTimer = null
let roomPollDisposed = false
let roomSnapshot = ''
async function refreshRoomStatus() {
  try {
    const [r, s] = await Promise.all([
      api.get('/rooms', { silent: true }), api.get('/sessions/active', { silent: true })
    ])
    const snap = JSON.stringify([r, s])
    if (snap !== roomSnapshot) { roomSnapshot = snap; rooms.value = r; sessions.value = s }
  } catch (e) {
    // 刷新失败保留上次数据，间隔 1 秒再试，避免错误提示刷屏
    await new Promise(resolve => setTimeout(resolve, 1000))
  }
}
function scheduleRoomPoll() {
  if (roomPollDisposed || roomPollTimer) return
  roomPollTimer = setTimeout(async () => {
    roomPollTimer = null
    if (roomPollDisposed || tab.value !== 'ops' || document.hidden) return
    await refreshRoomStatus()
    if (!roomPollDisposed && tab.value === 'ops' && !document.hidden) scheduleRoomPoll()
  }, ROOM_STATUS_POLL_MS)
}
function stopRoomPoll() {
  if (roomPollTimer) { clearTimeout(roomPollTimer); roomPollTimer = null }
}
function onRoomPollVisibility() {
  if (document.hidden) { stopRoomPoll(); return }
  if (tab.value === 'ops') scheduleRoomPoll()
}
watch(tab, name => { if (name === 'ops') scheduleRoomPoll(); else stopRoomPoll() })
document.addEventListener('visibilitychange', onRoomPollVisibility)
if (tab.value === 'ops') scheduleRoomPoll()

const opsSummary = computed(() => {
  const d = new Date(); const p = n => String(n).padStart(2, '0')
  const todayStr = `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`
  const todayRevenue = bills.value.filter(b => (b.settledAt || '').startsWith(todayStr)).reduce((s, b) => s + Number(b.paidAmount || 0), 0)
  return {
    free: rooms.value.filter(r => r.status === 0).length,
    inUse: sessions.value.length,
    waiting: bookings.value.filter(b => b.status === 1).length,
    todayRevenue: todayRevenue.toFixed(2)
  }
})

function logout() { localStorage.clear(); router.push('/login') }
async function runNotifyTasks() {
  const r = await api.post('/notifications/run-tasks')
  ElMessage.success(`检查完成：待支付超时取消 ${r.payTimeout} 条、开场提醒 ${r.startRemind} 条、释放提醒 ${r.releaseRemind} 条、超时 ${r.overtime} 条、存茶临期 ${r.teaExpire} 条、爽约 ${r.noShow} 条`)
}
const isFuture = s => !!s && new Date(String(s).replace(' ', 'T')).getTime() > Date.now()
async function loadConfigs() {
  try {
    const list = await api.get('/config')
    configs.value = (list || []).map(c => ({ ...c, _val: Number(c.cfgValue) }))
  } catch (e) { configs.value = [] }
}
async function saveConfigs() {
  if (!configs.value.length) return
  const body = {}
  configs.value.forEach(c => { body[c.cfgKey] = String(c._val) })
  try {
    const list = await api.put('/config', body)
    configs.value = (list || []).map(c => ({ ...c, _val: Number(c.cfgValue) }))
    ElMessage.success('运营规则已保存，立即生效')
  } catch (e) { await loadConfigs() }
}
async function resetCredit(row) {
  await ElMessageBox.confirm(`确认解除会员「${row.nickname}」的预订限制并清零爽约次数？`, '解除限制', { type: 'warning' })
  await api.post(`/members/${row.id}/reset-credit`)
  ElMessage.success('已解除限制并清零爽约次数')
  await loadBase()
}
function onTabChange(name) {
  if (name === 'stats') nextTick(loadStats)
  else if (name === 'ops') loadBase()
  else if (name === 'rooms' && canManage) loadConfigs()
  else if (name === 'staff' && canManage) loadStaff()
  else if (name === 'teaStore') loadStoreAll()
}

// ---- 员工管理（店长） ----
const staffForm = reactive({ username: '', staffName: '', phone: '', role: 'CUSTOMER_SERVICE', password: '' })
async function loadStaff() {
  try { staffList.value = await api.get('/staff') } catch (e) { staffList.value = [] }
}
function openStaffDialog() {
  staffForm.username = ''; staffForm.staffName = ''; staffForm.phone = ''; staffForm.role = 'CUSTOMER_SERVICE'; staffForm.password = ''
  staffVisible.value = true
}
async function saveStaff() {
  if (!staffForm.username.trim() || !staffForm.staffName.trim()) return ElMessage.warning('请填写登录账号与员工姓名')
  if (staffForm.role === 'CUSTOMER_SERVICE' && !staffForm.phone.trim()) return ElMessage.warning('请填写客服联系电话')
  const body = { ...staffForm, password: staffForm.password.trim() || undefined }
  await api.post('/staff', body)
  ElMessage.success('员工已新增')
  staffVisible.value = false
  await loadStaff()
}
async function toggleStaff(row) {
  const next = row.status === 1 ? 0 : 1
  await ElMessageBox.confirm(`确认${next === 1 ? '启用' : '停用'}员工「${row.staffName}」？${next === 0 ? '停用后该账号将无法登录。' : ''}`, next === 1 ? '启用员工' : '停用员工', { type: 'warning' })
  await api.put(`/staff/${row.id}/status`, { status: next })
  ElMessage.success(next === 1 ? '已启用' : '已停用')
  await loadStaff()
}
async function resetStaffPassword(row) {
  try {
    const { value } = await ElMessageBox.prompt(
      `为员工「${row.staffName}（${row.username}）」设置新密码，重置后其旧登录状态将全部失效。`,
      '重置员工密码',
      {
        inputType: 'password',
        inputPlaceholder: '请输入 6~20 位新密码',
        inputValidator: v => {
          if (!v || v.length < 6 || v.length > 20) return '密码长度需为 6~20 位'
          if (v !== v.trim()) return '密码不能包含首尾空格'
          return true
        },
        confirmButtonText: '确认重置',
        cancelButtonText: '取消',
        type: 'warning'
      }
    )
    await api.put(`/staff/${row.id}/password`, { password: value })
    ElMessage.success(`已重置「${row.staffName}」的登录密码，请将新密码告知本人`)
    await loadStaff()
  } catch (e) {
    // 取消输入不提示；接口错误由 api 拦截器提示
  }
}

const roomStatus = s => ({ 0: '空闲', 1: '订厢锁定', 2: '在用', 3: '维护中' }[s] || '—')
const roomTag = s => ({ 0: 'success', 1: 'warning', 2: 'warning', 3: 'danger' }[s] || 'info')
const bookingStatus = s => ({ 0: '待支付', 1: '已支付', 2: '已核销', 3: '已完成', 4: '已取消', 5: '已爽约' }[s] || '—')
const bookingTag = s => ({ 0: 'warning', 1: 'primary', 2: 'success', 3: 'success', 4: 'info', 5: 'danger' }[s] || 'info')
const sessionStatus = s => ({ 1: '使用中', 2: '临时离场', 3: '待结算', 4: '已结算', 5: '已超时' }[s] || '—')
const segType = t => ({ 1: '分时', 2: '包段', 3: '阶梯', 4: '起步补差', 5: '换厢结转' }[t] || t)
const sessionOfRoom = id => sessions.value.find(s => s.roomId === id)

// ---- 计时收费：实时预估与计时时钟（运营台核心展示） ----
const nowTick = ref(Date.now())
let clockTimer = setInterval(() => { nowTick.value = Date.now() }, 1000)
const sessionEst = ref({})
const estOf = r => sessionEst.value[r.id] || {}
const estFee = r => { const e = sessionEst.value[r.id]; return e ? money(e.payableAmount) : '—' }
const estTotal = computed(() => sessions.value.reduce((sum, s) => sum + Number(sessionEst.value[s.id]?.payableAmount || 0), 0).toFixed(2))
async function loadSessionEstimates() {
  const list = sessions.value || []
  if (!list.length) { sessionEst.value = {}; return }
  const next = {}
  await Promise.all(list.map(async s => {
    try { next[s.id] = await api.get(`/sessions/${s.id}/estimate`, { silent: true }) } catch (e) { /* 忽略单次预估失败 */ }
  }))
  sessionEst.value = next
}
function elapsedClock(s) {
  const a = s && s.checkinTime ? new Date(String(s.checkinTime).replace(' ', 'T')) : null
  if (!a || isNaN(a.getTime())) return '00:00:00'
  const total = Math.max(0, Math.floor((nowTick.value - a.getTime()) / 1000))
  const h = String(Math.floor(total / 3600)).padStart(2, '0')
  const m = String(Math.floor((total % 3600) / 60)).padStart(2, '0')
  const sec = String(total % 60).padStart(2, '0')
  return h === '00' ? `${m}:${sec}` : `${h}:${m}:${sec}`
}
let estTimer = setInterval(() => {
  if (tab.value === 'ops' && !document.hidden && sessions.value.length) loadSessionEstimates()
}, 5000)
const teaStatus = s => ({ 1: '在存', 2: '临期', 3: '已取回', 4: '已报损' }[s] || '—')
const txnTypeName = t => ({ 1: '充值', 2: '赠送', 3: '消费', 4: '退款' }[t] || t)
const dayTypeName = t => ({ 1: '工作日', 2: '周末', 3: '节假日' }[t] || t)
const teaReminders = computed(() => teaList.value.filter(t => t.nearExpire || (t.status === 1 && t.daysLeft < 0)))

// ---- 订厢 ----
const money = v => Number(v ?? 0).toFixed(2)
const bookForm = reactive({ memberId: null, roomId: null, range: [], usePackage: false })
const quoteTime = ref(null), quotePkg = ref(null)
const adminPkgAvailable = computed(() => !!(quotePkg.value && quotePkg.value.packageUsed))
const cheaperPlan = computed(() => {
  if (!quoteTime.value || !adminPkgAvailable.value) return null
  const a = Number(quoteTime.value.payableAmount), b = Number(quotePkg.value.payableAmount)
  return b < a ? 'pkg' : a < b ? 'time' : null
})
const quoteInfo = computed(() => (bookForm.usePackage ? quotePkg.value : quoteTime.value))
async function doQuote() {
  if (!bookForm.roomId || !bookForm.range || bookForm.range.length !== 2) return ElMessage.warning('请选择包厢与起止时间')
  const base = { roomId: bookForm.roomId, memberId: bookForm.memberId, startTime: bookForm.range[0], endTime: bookForm.range[1] }
  try {
    const [t, p] = await Promise.all([
      api.post('/bookings/quote', { ...base, usePackage: false }),
      api.post('/bookings/quote', { ...base, usePackage: true }).catch(() => null)
    ])
    quoteTime.value = t
    quotePkg.value = p
    // 默认选中更省的一种计费方式
    bookForm.usePackage = !!(p && p.packageUsed && Number(p.payableAmount) < Number(t.payableAmount))
  } catch (e) {
    quoteTime.value = null; quotePkg.value = null
  }
}
async function createBooking() {
  if (!bookForm.memberId || !bookForm.roomId || !bookForm.range || bookForm.range.length !== 2) return ElMessage.warning('请完整填写订厢信息')
  const res = await api.post('/bookings', {
    roomId: bookForm.roomId, memberId: bookForm.memberId,
    startTime: bookForm.range[0], endTime: bookForm.range[1], usePackage: bookForm.usePackage
  })
  ElMessage.success(`订厢成功：${res.bookingNo}，应付 ￥${res.totalAmount}，入场码 ${res.entryCode}`)
  quoteTime.value = null; quotePkg.value = null; bookForm.range = []
  await loadBase()
}

// ---- 核销 ----
const checkinVisible = ref(false), currentBooking = ref(null), checkinTime = ref('')
function openCheckin(row) { currentBooking.value = row; checkinTime.value = nowStr(); checkinVisible.value = true }
async function doCheckin() {
  await api.post('/sessions/checkin', { bookingId: currentBooking.value.id, checkinTime: checkinTime.value })
  ElMessage.success('核销成功，已开始计时')
  checkinVisible.value = false
  await loadBase()
}
async function payBooking(row, payMethod) {
  await api.post(`/bookings/${row.id}/pay`, { payMethod })
  ElMessage.success('支付成功')
  await loadBase()
}
async function cancelBooking(row) {
  await ElMessageBox.confirm('确认取消该订厢单？将按距离开场时间执行退改规则。', '取消订厢', { type: 'warning' })
  const res = await api.post(`/bookings/${row.id}/cancel`, { reason: '门店/顾客取消' })
  ElMessage.success(`已取消，退款 ￥${res.refundAmount}`)
  await loadBase()
}
// ---- 改约 ----
const rescheduleVisible = ref(false), rescheduleRow = ref(null)
const rescheduleForm = reactive({ roomId: null, range: [] })
function openReschedule(row) {
  rescheduleRow.value = row; rescheduleForm.roomId = row.roomId
  rescheduleForm.range = [row.startTime, row.endTime]; rescheduleVisible.value = true
}
async function doReschedule() {
  if (!rescheduleForm.range || rescheduleForm.range.length !== 2) return ElMessage.warning('请选择新时段')
  const res = await api.post(`/bookings/${rescheduleRow.value.id}/reschedule`, {
    roomId: rescheduleForm.roomId, startTime: rescheduleForm.range[0], endTime: rescheduleForm.range[1]
  })
  ElMessage.success('改约成功：' + res.message)
  rescheduleVisible.value = false
  await loadBase()
}
// ---- 临时离场 / 返回 ----
async function toggleLeave(row, action) {
  await api.post(`/sessions/${row.id}/${action}`)
  ElMessage.success(action === 'leave' ? '已登记临时离场，计时继续' : '已返回，继续计时')
  await loadBase()
}

// ---- 续时 ----
const extendVisible = ref(false), extendInfo = ref(null), extendMinutes = ref(60), extendSession = ref(null)
async function openExtend(row) {
  extendSession.value = row
  extendInfo.value = await api.get(`/sessions/${row.id}/extend-info`)
  extendMinutes.value = Math.min(60, Math.max(30, extendInfo.value.maxExtendMinutes || 30))
  extendVisible.value = true
}
async function doExtend() {
  await api.post(`/sessions/${extendSession.value.id}/extend`, { minutes: extendMinutes.value })
  ElMessage.success('续时成功')
  extendVisible.value = false
  await loadBase()
}

// ---- 换厢 ----
const changeVisible = ref(false), changeSession = ref(null)
const changeForm = reactive({ targetRoomId: null, switchTime: '' })
function openChange(row) {
  changeSession.value = row; changeForm.targetRoomId = null; changeForm.switchTime = nowStr(); changeVisible.value = true
}
async function doChangeRoom() {
  if (!changeForm.targetRoomId) return ElMessage.warning('请选择目标包厢')
  const res = await api.post(`/sessions/${changeSession.value.id}/change-room`, changeForm)
  ElMessage.success(`换厢成功，已结转 ${res.transferAddedMinutes} 分钟 / ￥${res.transferAddedAmount}`)
  changeVisible.value = false
  await loadBase()
}

// ---- 结算 ----
const checkoutVisible = ref(false), checkoutSession = ref(null), checkoutEst = ref(null)
let checkoutEstSeq = 0
async function loadCheckoutEstimate() {
  const s = checkoutSession.value
  if (!s || !checkoutForm.endTime) { checkoutEst.value = null; return }
  const seq = ++checkoutEstSeq
  try {
    const e = await api.get(`/sessions/${s.id}/estimate`, { params: { at: checkoutForm.endTime }, silent: true })
    if (seq === checkoutEstSeq) checkoutEst.value = e
  } catch (e) { if (seq === checkoutEstSeq) checkoutEst.value = null }
}
const checkoutForm = reactive({ endTime: '', payMethod: 'WALLET', couponId: null, manualDiscount: '', adjustReason: '' })
watch(() => checkoutForm.endTime, () => { if (checkoutVisible.value) loadCheckoutEstimate() })
const checkoutCoupons = ref([])
const couponLabel = c => `${c.couponName}（${c.discountType === 2 ? (Number(c.faceValue) * 10).toFixed(1) + '折' : '减' + c.faceValue + '元'}，满${c.minAmount}可用）`
const billVisible = ref(false), currentBill = ref(null)
async function openCheckout(row) {
  checkoutSession.value = row
  Object.assign(checkoutForm, { endTime: nowStr(30), payMethod: 'WALLET', couponId: null, manualDiscount: '', adjustReason: '' })
  checkoutEst.value = null
  try {
    const list = await api.get('/coupons', { params: { memberId: row.memberId } })
    const now = new Date()
    checkoutCoupons.value = list.filter(c => c.status === 0 && new Date(c.validFrom.replace(' ', 'T')) <= now && new Date(c.validTo.replace(' ', 'T')) >= now)
  } catch (e) { checkoutCoupons.value = [] }
  checkoutVisible.value = true
  loadCheckoutEstimate()
}
async function doCheckout() {
  const payload = {
    endTime: checkoutForm.endTime, payMethod: checkoutForm.payMethod, couponId: checkoutForm.couponId || null,
    manualDiscount: canManage && checkoutForm.manualDiscount !== '' ? checkoutForm.manualDiscount : null,
    adjustReason: checkoutForm.adjustReason
  }
  const res = await api.post(`/sessions/${checkoutSession.value.id}/checkout`, payload)
  ElMessage.success(`结算成功，实付 ￥${res.paidAmount}`)
  checkoutVisible.value = false
  currentBill.value = res; billVisible.value = true
  await loadBase()
}
async function openBill(row) { currentBill.value = await api.get(`/bills/${row.id}`); billVisible.value = true }

// ---- 包厢与价格 ----
const roomVisible = ref(false), roomForm = reactive({ id: null, roomNo: '', roomName: '', roomType: '', capacity: 4, equipment: '', remark: '' })
function openRoom(row) {
  if (row) Object.assign(roomForm, row); else Object.assign(roomForm, { id: null, roomNo: '', roomName: '', roomType: '小包', capacity: 4, equipment: '', remark: '' })
  roomVisible.value = true
}
async function saveRoom() {
  const { id, ...body } = roomForm
  if (id) await api.put(`/rooms/${id}`, body); else await api.post('/rooms', body)
  ElMessage.success('保存成功'); roomVisible.value = false; await loadBase()
}
async function toggleFix(row, status) {
  await api.put(`/rooms/${row.id}/status?status=${status}`)
  ElMessage.success(status === 3 ? '已设为维护中' : '已恢复营业'); await loadBase()
}
const priceVisible = ref(false), priceRoom = ref(null), priceData = ref(null)
const ruleForm = reactive({ dayType: 1, periodType: 1, startTime: '08:00', endTime: '18:00', unitPrice: '' })
async function openPrice(row) {
  priceRoom.value = row
  priceData.value = await api.get(`/rooms/${row.id}/price`)
  priceVisible.value = true
}
async function addRule() {
  await api.post(`/rooms/${priceRoom.value.id}/rules`, ruleForm)
  ElMessage.success('已添加规则')
  priceData.value = await api.get(`/rooms/${priceRoom.value.id}/price`)
}
async function deleteRule(row) {
  await ElMessageBox.confirm('确认删除该价格规则？', '提示', { type: 'warning' })
  await api.delete(`/price-rules/${row.id}`)
  priceData.value = await api.get(`/rooms/${priceRoom.value.id}/price`)
}
async function savePackage() {
  const p = priceData.value.packageRule
  await api.put(`/rooms/${priceRoom.value.id}/package`, {
    packageHours: p.packageHours, packagePrice: p.packagePrice, stepMinutes: p.stepMinutes,
    stepPrice: p.stepPrice, startPrice: p.startPrice, minSpend: p.minSpend
  })
  ElMessage.success('包段规则已保存')
  priceData.value = await api.get(`/rooms/${priceRoom.value.id}/price`)
}

// ---- 会员 ----
const rechargeVisible = ref(false), rechargeMember = ref(null), rechargeForm = reactive({ amount: '', giftAmount: '', giftMonths: 12 })
function openRecharge(row) { rechargeMember.value = row; Object.assign(rechargeForm, { amount: '', giftAmount: '', giftMonths: 12 }); rechargeVisible.value = true }
async function doRecharge() {
  await api.post(`/members/${rechargeMember.value.id}/recharge`, rechargeForm)
  ElMessage.success('充值成功'); rechargeVisible.value = false; await loadBase()
}
const couponVisible = ref(false), couponMember = ref(null)
const couponForm = reactive({ couponName: '', discountType: 1, faceValue: '', minAmount: '0', validDays: 30 })
function openCoupon(row) {
  couponMember.value = row
  Object.assign(couponForm, { couponName: '', discountType: 1, faceValue: '', minAmount: '0', validDays: 30 })
  couponVisible.value = true
}
async function doIssueCoupon() {
  await api.post('/coupons', { memberId: couponMember.value.id, ...couponForm })
  ElMessage.success('优惠券已发放')
  couponVisible.value = false
}
const txnVisible = ref(false), txnMember = ref(null), txnList = ref([])
async function openMemberTxns(row) {
  txnMember.value = row; txnList.value = await api.get(`/members/${row.id}/transactions`); txnVisible.value = true
}

// ---- 存茶 ----
const teaAddVisible = ref(false), teaAddForm = reactive({ memberId: null, teaName: '', category: '', totalGrams: '', storageDate: '', shelfLifeDays: 180, remark: '' })
function openTeaAdd() {
  Object.assign(teaAddForm, { memberId: null, teaName: '', category: '', totalGrams: '', storageDate: nowStr().slice(0, 10), shelfLifeDays: 180, remark: '' })
  teaAddVisible.value = true
}
async function doTeaAdd() {
  const res = await api.post('/tea', teaAddForm)
  ElMessage.success('寄存成功，罐号 ' + res.canNo); teaAddVisible.value = false; await loadBase()
}
const consumeVisible = ref(false), consumeTarget = ref(null), consumeForm = reactive({ grams: '', remark: '' })
function openConsume(row) { consumeTarget.value = row; consumeForm.grams = ''; consumeForm.remark = ''; consumeVisible.value = true }
async function doConsume() {
  const res = await api.post(`/tea/${consumeTarget.value.id}/consume`, consumeForm)
  ElMessage.success('已取用，剩余 ' + res.remainingGrams + ' 克'); consumeVisible.value = false; await loadBase()
}
const renewVisible = ref(false), renewTarget = ref(null), renewDays = ref(90)
function openRenew(row) { renewTarget.value = row; renewDays.value = 90; renewVisible.value = true }
async function doRenew() {
  await api.post(`/tea/${renewTarget.value.id}/renew`, { days: renewDays.value })
  ElMessage.success('续存成功'); renewVisible.value = false; await loadBase()
}
async function doTakeBack(row) {
  await ElMessageBox.confirm('确认顾客取回剩余茶叶？剩余量将清零并记为已取回。', '存茶取回', { type: 'warning' })
  await api.post(`/tea/${row.id}/take-back`)
  ElMessage.success('已登记取回'); await loadBase()
}
const inventoryVisible = ref(false), inventoryTarget = ref(null)
const inventoryForm = reactive({ actualGrams: '', remark: '' })
function openInventory(row) {
  inventoryTarget.value = row; inventoryForm.actualGrams = String(row.remainingGrams); inventoryForm.remark = ''
  inventoryVisible.value = true
}
async function doInventory() {
  await api.post(`/tea/${inventoryTarget.value.id}/inventory`, inventoryForm)
  ElMessage.success('盘点完成，已按实盘数调整台账'); inventoryVisible.value = false; await loadBase()
}
const lossVisible = ref(false), lossTarget = ref(null), lossForm = reactive({ grams: '', remark: '' })
function openLoss(row) { lossTarget.value = row; lossForm.grams = ''; lossForm.remark = ''; lossVisible.value = true }
async function doLoss() {
  await api.post(`/tea/${lossTarget.value.id}/loss`, lossForm)
  ElMessage.success('报损已登记'); lossVisible.value = false; await loadBase()
}
const usagesVisible = ref(false), usageTarget = ref(null), usageList = ref([])
async function openTeaUsages(row) {
  usageTarget.value = row; usageList.value = await api.get(`/tea/${row.id}/usages`); usagesVisible.value = true
}

// ---- 统计 ----
const statRange = ref([nowStr(-6 * 1440).slice(0, 10), nowStr().slice(0, 10)])
const stats = ref(null)
const chartDaily = ref(null), chartRoom = ref(null), chartHour = ref(null)
const opLogs = ref([])
const auditLogs = ref([])
let chartInstances = []

// ---- 订厢单 / 账单条件查询 ----
const bookingStatusOptions = [
  { value: 0, label: '待支付' }, { value: 1, label: '已支付' }, { value: 2, label: '已核销' },
  { value: 3, label: '已完成' }, { value: 4, label: '已取消' }, { value: 5, label: '已爽约' }
]
const memberPhone = computed(() => {
  const m = {}
  members.value.forEach(x => { m[x.id] = x.phone || '' })
  return m
})
const norm = v => String(v == null ? '' : v).trim().toLowerCase()
const blankVal = v => v === null || v === undefined || v === ''

const EMPTY_SLOT = () => ({ date: '', start: '', end: '' })
const bookingFilter = reactive({ keyword: '', status: null, roomId: null, range: EMPTY_SLOT() })
const billFilter = reactive({ keyword: '', payMethod: null, range: EMPTY_SLOT() })

const filteredBookings = computed(() => {
  const kw = norm(bookingFilter.keyword)
  const slot = bookingFilter.range || {}
  return bookings.value.filter(b => {
    if (!blankVal(bookingFilter.status) && Number(b.status) !== Number(bookingFilter.status)) return false
    if (!blankVal(bookingFilter.roomId) && Number(b.roomId) !== Number(bookingFilter.roomId)) return false
    const st = String(b.startTime || '')
    if (slot.date) {
      if (st.slice(0, 10) !== slot.date) return false
      const clock = st.slice(11, 16)
      if (slot.start && clock < slot.start) return false
      if (slot.end && clock > slot.end) return false
    }
    if (kw) {
      const hay = norm([b.bookingNo, b.memberName, memberPhone.value[b.memberId], b.roomName, b.entryCode].join(' '))
      if (!hay.includes(kw)) return false
    }
    return true
  })
})
const filteredBills = computed(() => {
  const kw = norm(billFilter.keyword)
  const slot = billFilter.range || {}
  return bills.value.filter(bl => {
    if (!blankVal(billFilter.payMethod) && Number(bl.payMethod) !== Number(billFilter.payMethod)) return false
    const dt = String(bl.settledAt || bl.createdAt || '')
    if (slot.date) {
      if (dt.slice(0, 10) !== slot.date) return false
      const clock = dt.slice(11, 16)
      if (slot.start && clock < slot.start) return false
      if (slot.end && clock > slot.end) return false
    }
    if (kw) {
      const hay = norm([bl.billNo, bl.bookingNo, bl.memberName, memberPhone.value[bl.memberId], bl.roomName].join(' '))
      if (!hay.includes(kw)) return false
    }
    return true
  })
})
function resetBookingFilter() {
  bookingFilter.keyword = ''; bookingFilter.status = null; bookingFilter.roomId = null; bookingFilter.range = EMPTY_SLOT()
}
function resetBillFilter() {
  billFilter.keyword = ''; billFilter.payMethod = null; billFilter.range = EMPTY_SLOT()
}

// ---- 列表分页 ----
const bookingsPager = usePager(filteredBookings, 10)
const billsPager = usePager(filteredBills, 10)
const membersPager = usePager(members, 10)
const teaPager = usePager(teaList, 10)
const staffPager = usePager(staffList, 10)
const logsPager = usePager(opLogs, 10)
const auditPager = usePager(auditLogs, 10)

watch(
  () => [bookingFilter.keyword, bookingFilter.status, bookingFilter.roomId, JSON.stringify(bookingFilter.range || {})],
  () => { bookingsPager.page = 1 }
)
watch(
  () => [billFilter.keyword, billFilter.payMethod, JSON.stringify(billFilter.range || {})],
  () => { billsPager.page = 1 }
)

async function loadLogs() { try { opLogs.value = await api.get('/logs', { params: { limit: 200 } }) } catch (e) {} }
async function loadAudits() { if (!canManage) return; try { auditLogs.value = await api.get('/audit/messages', { params: { limit: 200 } }) } catch (e) { auditLogs.value = [] } }
async function loadStats() {
  stats.value = await api.get('/stats/overview', { params: { from: statRange.value?.[0], to: statRange.value?.[1] } })
  if (canManage) { loadLogs(); loadAudits() }
  await nextTick()
  renderCharts()
}
function initChart(el, option) {
  if (!el) return
  let ins = echarts.getInstanceByDom(el)
  if (!ins) ins = echarts.init(el)
  ins.setOption(option, true)
  chartInstances.push(ins)
}
function renderCharts() {
  if (!stats.value) return
  const s = stats.value
  initChart(chartDaily.value, {
    tooltip: { trigger: 'axis' }, grid: { left: 50, right: 24, top: 30, bottom: 30 },
    xAxis: { type: 'category', data: s.dailyRevenue.map(x => x.date) },
    yAxis: { type: 'value' },
    series: [{ type: 'bar', data: s.dailyRevenue.map(x => x.revenue), itemStyle: { color: '#2f7a71' }, barMaxWidth: 26, label: { show: true, position: 'top' } }]
  })
  initChart(chartRoom.value, {
    tooltip: { trigger: 'axis' }, grid: { left: 60, right: 24, top: 30, bottom: 30 },
    xAxis: { type: 'category', data: s.roomUtilization.map(x => x.roomName) },
    yAxis: { type: 'value', max: 100 },
    series: [{ type: 'bar', data: s.roomUtilization.map(x => x.rate), itemStyle: { color: '#c58a2c' }, barMaxWidth: 40, label: { show: true, position: 'top', formatter: '{c}%' } }]
  })
  initChart(chartHour.value, {
    tooltip: { trigger: 'axis' }, grid: { left: 40, right: 24, top: 30, bottom: 30 },
    xAxis: { type: 'category', data: s.hourlyHeat.map(x => x.hour + ':00') },
    yAxis: { type: 'value', minInterval: 1 },
    series: [{ type: 'line', smooth: true, data: s.hourlyHeat.map(x => x.count), itemStyle: { color: '#14524c' }, areaStyle: { color: 'rgba(20,82,76,.12)' } }]
  })
}
onBeforeUnmount(() => {
  chartInstances.forEach(c => c && c.dispose()); chartInstances = []
  roomPollDisposed = true; stopRoomPoll()
  document.removeEventListener('visibilitychange', onRoomPollVisibility)
  clearInterval(clockTimer); clearInterval(estTimer)
})

// ---- 店内茶品 / 自助选茶 ----
const storeTeaCategories = ['绿茶', '红茶', '乌龙茶', '黑茶', '白茶', '花茶', '其他']
const storeItemPager = usePager(storeTeaItems, 10)
const storeOrderFilter = ref('')
const filteredStoreOrders = computed(() => storeOrderFilter.value === '' || storeOrderFilter.value === null
  ? storeTeaOrders.value
  : storeTeaOrders.value.filter(o => Number(o.status) === Number(storeOrderFilter.value)))
const storeOrderPager = usePager(filteredStoreOrders, 10)
const stockLogType = t => ({ 1: '入库', 2: '售出', 3: '报损', 4: '盘点', 5: '取消退回' }[t] || '—')

async function loadStoreTea() { try { storeTeaItems.value = await api.get('/store-tea/items') } catch (e) { storeTeaItems.value = [] } }
async function loadStoreOrders() { try { storeTeaOrders.value = await api.get('/store-tea/orders') } catch (e) { storeTeaOrders.value = [] } }
function loadStoreAll() { loadStoreTea(); loadStoreOrders() }

const teaItemVisible = ref(false), teaItemEditing = ref(null)
const teaItemForm = reactive({ teaName: '', category: '绿茶', price: 48, servingGrams: 8, stockGrams: 200, description: '', sortNo: 99 })
function openTeaItem(row) {
  teaItemEditing.value = row || null
  if (row) Object.assign(teaItemForm, { teaName: row.teaName, category: row.category, price: Number(row.price), servingGrams: Number(row.servingGrams), stockGrams: 0, description: row.description || '', sortNo: Number(row.sortNo || 0) })
  else Object.assign(teaItemForm, { teaName: '', category: '绿茶', price: 48, servingGrams: 8, stockGrams: 200, description: '', sortNo: 99 })
  teaItemVisible.value = true
}
async function saveTeaItem() {
  const name = String(teaItemForm.teaName || '').trim()
  if (!name) return ElMessage.warning('请填写茶品名称')
  if (!teaItemForm.category) return ElMessage.warning('请选择品类')
  const price = Number(teaItemForm.price)
  if (!price || price <= 0) return ElMessage.warning('请填写正确的每份价格')
  const body = {
    teaName: name, category: String(teaItemForm.category).trim(), price,
    servingGrams: Number(teaItemForm.servingGrams), description: String(teaItemForm.description || '').trim(),
    sortNo: Number(teaItemForm.sortNo || 0)
  }
  if (teaItemEditing.value) {
    await api.put(`/store-tea/items/${teaItemEditing.value.id}`, body)
    ElMessage.success('茶品已更新')
  } else {
    body.stockGrams = Number(teaItemForm.stockGrams || 0)
    await api.post('/store-tea/items', body)
    ElMessage.success('茶品已新增')
  }
  teaItemVisible.value = false
  await loadStoreAll()
}
async function toggleTeaItem(row) {
  const next = row.status === 1 ? 0 : 1
  await ElMessageBox.confirm(next === 0 ? `确认下架「${row.teaName}」？下架后顾客端不再显示该茶品。` : `确认重新上架「${row.teaName}」？`, next === 0 ? '下架茶品' : '上架茶品', { type: 'warning' })
  await api.put(`/store-tea/items/${row.id}`, { status: next })
  ElMessage.success(next === 1 ? '已上架' : '已下架')
  await loadStoreTea()
}

const stockInVisible = ref(false), stockInTarget = ref(null), stockInForm = reactive({ grams: 100, remark: '' })
function openStockIn(row) { stockInTarget.value = row; stockInForm.grams = 100; stockInForm.remark = ''; stockInVisible.value = true }
async function doStockIn() {
  const g = Number(stockInForm.grams)
  if (!g || g <= 0) return ElMessage.warning('请填写入库克数')
  await api.post(`/store-tea/items/${stockInTarget.value.id}/stock-in`, { grams: g, remark: stockInForm.remark })
  ElMessage.success('入库成功')
  stockInVisible.value = false
  await loadStoreAll()
}

const invVisible = ref(false), invTarget = ref(null), invForm = reactive({ actualGrams: 0, remark: '' })
function openStockInventory(row) { invTarget.value = row; invForm.actualGrams = Number(row.stockGrams || 0); invForm.remark = ''; invVisible.value = true }
async function doStockInventory() {
  const v = Number(invForm.actualGrams)
  if (Number.isNaN(v) || v < 0) return ElMessage.warning('请填写实盘克数')
  await api.post(`/store-tea/items/${invTarget.value.id}/inventory`, { actualGrams: v, remark: invForm.remark })
  ElMessage.success('盘点完成，差异已记入流水')
  invVisible.value = false
  await loadStoreAll()
}

const storeLossVisible = ref(false), storeLossTarget = ref(null), storeLossForm = reactive({ grams: 1, remark: '' })
function openStoreLoss(row) { storeLossTarget.value = row; storeLossForm.grams = 1; storeLossForm.remark = ''; storeLossVisible.value = true }
async function doStoreLoss() {
  const g = Number(storeLossForm.grams)
  if (!g || g <= 0) return ElMessage.warning('请填写报损克数')
  await api.post(`/store-tea/items/${storeLossTarget.value.id}/loss`, { grams: g, remark: storeLossForm.remark })
  ElMessage.success('报损已登记，库存已扣减')
  storeLossVisible.value = false
  await loadStoreAll()
}

const storeLogsVisible = ref(false), storeLogsTarget = ref(null)
async function openStockLogs(row) {
  storeLogsTarget.value = row
  try { storeTeaLogs.value = await api.get(`/store-tea/items/${row.id}/logs`) } catch (e) { storeTeaLogs.value = [] }
  storeLogsVisible.value = true
}

async function serveStoreOrder(row) {
  await ElMessageBox.confirm(`确认为 ${row.memberName} 备好「${row.itemName}」×${row.qty} 份，并标记为已出茶？`, '出茶确认', { type: 'info' })
  await api.post(`/store-tea/orders/${row.id}/serve`)
  ElMessage.success('已出茶，已通知顾客')
  await loadStoreOrders()
}
async function cancelStoreOrder(row) {
  await ElMessageBox.confirm(`确认取消 ${row.memberName} 的「${row.itemName}」×${row.qty} 份订单？库存将退回，支付金额按原路退回（演示）。`, '取消选茶订单', { type: 'warning' })
  await api.post(`/store-tea/orders/${row.id}/cancel`, { reason: '门店取消' })
  ElMessage.success('订单已取消，库存已退回')
  await loadStoreAll()
}

</script>

<style scoped>
.sub-title { margin: 0 0 8px; font-size: 13px; color: #14524c; }
.rules-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(230px, 1fr)); gap: 12px 18px; }
.rule-item { display: flex; flex-direction: column; gap: 5px; }
.rule-item > label { font-size: 12px; color: #6b7a77; font-weight: 600; }
.rule-input { display: flex; align-items: center; gap: 6px; }
.book-form { display: grid; grid-template-columns: 220px 200px 1fr; gap: 12px; align-items: end; }
.bf-item { display: flex; flex-direction: column; gap: 5px; min-width: 0; }
.bf-item.full { grid-column: 1 / -1; }
.bf-item > label { font-size: 12px; color: #6b7a77; font-weight: 600; padding-left: 2px; }
.bf-actions { grid-column: 1 / -1; display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.filter-bar { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; margin: -2px 0 12px; }
.filter-bar :deep(.el-date-editor) { max-width: 100%; }
.filter-count { font-size: 12.5px; white-space: nowrap; }
.quote-line { margin-top: 10px; font-size: 13px; color: #4a5f5b; background: #f5fbfa; border: 1px solid #e0eeeb; border-radius: 10px; padding: 8px 12px; line-height: 1.9; }
.admin-plan-row { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; margin-top: 10px; font-size: 13px; }
.admin-plan { display: inline-flex; align-items: center; gap: 6px; font: inherit; font-size: 13px; font-weight: 600; color: #21433f; cursor: pointer;
  border: 1.5px solid #dfe9e7; border-radius: 10px; padding: 7px 12px; background: #fff; transition: border-color .15s, background .15s; }
.admin-plan:hover { border-color: #8fc2b8; }
.admin-plan.active { border-color: #14524c; background: #f2faf8; box-shadow: 0 0 0 2px rgba(20, 82, 76, .12); color: #14524c; }
.quote-line b { color: #14524c; font-size: 15px; }
.seg-chip { margin-left: 8px; color: #6a7c78; }
@media (max-width: 900px) {
  .book-form { grid-template-columns: 1fr 1fr; }
}
@media (max-width: 640px) {
  .book-form { grid-template-columns: 1fr; }
}
.mb12 { margin-bottom: 12px; }
/* ---------- 计时收费核心展示 ---------- */
.live-elapsed { font-variant-numeric: tabular-nums; font-weight: 700; color: #14524c; letter-spacing: .5px; }
.live-elapsed.over { color: #c74a4a; }
.live-fee { color: #b06412; font-variant-numeric: tabular-nums; }
.over-note { font-size: 11px; color: #c74a4a; line-height: 1.4; }
.est-box { margin: 2px 0 10px; padding: 10px 12px; border-radius: 12px; background: #fdf8ef; border: 1px solid #f0e2c8; }
.est-main { display: flex; justify-content: space-between; align-items: baseline; gap: 8px; }
.est-main span { font-size: 12.5px; color: #7a6a4f; }
.est-main b { font-size: 22px; font-weight: 800; color: #b06412; font-variant-numeric: tabular-nums; }
.est-sub { margin-top: 4px; font-size: 11.5px; color: #8a7a5f; line-height: 1.6; }
.est-segs { margin: 6px 0 2px; display: flex; flex-wrap: wrap; }
.est-segs .seg-chip { margin: 0 6px 4px 0; padding: 1px 7px; background: #fff; border: 1px solid #efe0c6; border-radius: 8px; color: #7a6a4f; font-size: 11px; }
:deep(.el-tabs__item.is-active) { color: #14524c; }
:deep(.el-tabs__active-bar) { background-color: #14524c; }
</style>
