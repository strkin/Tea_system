<template>
  <div class="cust-app">
    <header class="cust-header">
      <div class="cust-header-inner">
        <div class="cust-brand"><span class="logo-mark">茶</span><span>共享茶室</span><span class="brand-badge">计时收费</span></div>
        <div class="cust-head-actions">
          <button class="head-link head-service" @click="goService">联系客服</button>
          <NotificationBell />
          <button class="head-link" @click="changePwdVisible = true">修改密码</button>
          <button class="head-link" @click="logout">退出</button>
        </div>
      </div>
    </header>

    <main class="cust-main">
      <div v-if="storeStatus.resting" class="store-rest-banner">
        <b>店铺停业中</b>：{{ storeStatus.reason || '门店临时停业，暂停新预订' }}；恢复营业后可继续预订，给您带来不便敬请谅解。
      </div>
      <!-- 会员信息 -->
      <section class="wallet-card" v-if="member">
        <div class="wallet-top">
          <div>
            <div class="hello-name">你好，{{ member.nickname }}</div>
            <div class="hello-sub">{{ member.phone }} · {{ member.memberLevel }} 级会员 · {{ (Number(member.discountRate) * 10).toFixed(1) }} 折</div>
          </div>
          <div class="wallet-btns">
            <el-button size="small" type="primary" round class="recharge-btn" @click="openRecharge">充值</el-button>
            <el-button size="small" round @click="openMyCoupons">优惠券</el-button>
            <el-button size="small" round @click="openMyTxns">余额流水</el-button>
          </div>
        </div>
        <div class="wallet-balances">
          <div class="bal-item"><span>储值余额</span><b>￥{{ Number(member.principalBalance).toFixed(2) }}</b></div>
          <div class="bal-item gift"><span>赠送金额</span><b>￥{{ Number(member.giftBalance).toFixed(2) }}</b></div>
        </div>
        <div class="wallet-expire" v-if="member.giftExpireAt">赠送金额有效期至 {{ member.giftExpireAt.slice(0, 10) }}</div>
        <div class="wallet-credit">
          <template v-if="member.blacklistUntil && isFutureTime(member.blacklistUntil)">
            <el-tag size="small" type="danger" round>预订受限至 {{ member.blacklistUntil.slice(5, 16) }}</el-tag>
            <span class="muted">累计爽约 {{ member.noShowCount || 0 }} 次，请联系门店解除限制</span>
          </template>
          <template v-else>
            <el-tag size="small" type="success" round>守约正常</el-tag>
            <span class="muted">累计爽约 {{ member.noShowCount || 0 }} 次（超时未到店核销会记为爽约并影响后续预订）</span>
          </template>
        </div>
      </section>

      <!-- 主导航 -->
      <nav class="cust-nav">
        <button :class="{ active: tab === 'book' }" @click="switchTab('book')"><span class="nav-ico">订</span>订包厢</button>
        <button :class="{ active: tab === 'orders' }" @click="switchTab('orders')">
          <span class="nav-ico">单</span>我的订单<span class="nav-dot" v-if="pendingCount">{{ pendingCount }}</span>
        </button>
        <button :class="{ active: tab === 'tea' }" @click="switchTab('tea')"><span class="nav-ico">茶</span>我的存茶</button>
        <button :class="{ active: tab === 'teaMenu' }" @click="switchTab('teaMenu')"><span class="nav-ico">茗</span>选茶</button>
      </nav>

      <!-- 订包厢 -->
      <section v-show="tab === 'book'" class="tab-panel">
        <div class="card rec-card" v-if="rec && rec.items && rec.items.length">
          <div class="card-title">
            <span>为你推荐
              <span class="muted" style="font-weight:400;font-size:12px"> · {{ rec.profile.coldStart ? '新客精选' : '根据你的预订记录精选' }}</span>
            </span>
            <el-button size="small" round :loading="recLoading" @click="loadRecommendations(range?.[0])">刷新</el-button>
          </div>
          <p class="rec-desc">
            {{ rec.profile.description }}
            <span v-if="rec.profile.contextLabel" class="rec-ctx">已结合时段 {{ rec.profile.contextLabel }}</span>
          </p>
          <div class="rec-attn" v-if="rec.attentionFocus && rec.attentionFocus.length">
            <span class="attn-label">你常订的包厢</span>
            <span v-for="(a, i) in rec.attentionFocus" :key="i" class="attn-chip">{{ a.roomName }} {{ Math.round(a.weight * 100) }}%</span>
            <span class="attn-note">根据你近期的预订记录统计（仅展示前 3 项）</span>
          </div>
          <div class="rec-grid">
            <div v-for="it in rec.items" :key="it.roomId" class="rec-item" @click="bookRecommended(it)">
              <div class="rec-top">
                <div class="rec-name"><b>{{ it.roomName }}</b><span class="rec-type">{{ it.roomType }} · {{ it.capacity }} 人</span></div>
                <span class="rec-match"><i>匹配</i>{{ it.match }}%</span>
              </div>
              <div class="rec-reason">{{ it.reason }}</div>
              <div class="rec-tags"><span v-for="t in it.tags" :key="t" class="rec-tag">{{ t }}</span></div>
              <div class="rec-foot">
                <span class="muted">￥{{ it.priceFrom }} 起/时<span v-if="it.packagePrice"> · 包段 ￥{{ it.packagePrice }}/4h</span></span>
                <span class="rec-go">预订 ›</span>
              </div>
            </div>
          </div>
          <p class="muted rec-note">点击推荐包厢将按当前所选时段 {{ range?.[0]?.slice(5, 16) }} ~ {{ range?.[1]?.slice(5, 16) }} 试算并预订；也可在下方自行选择其他时段与包厢。</p>
        </div>
        <BookingStepper v-model="range" :rooms="availRooms" :searched="searched" :loading="searching"
          :recommended-ids="recommendedIds" @search="searchRooms" @select="openBook" />
        <div class="card tip-card">
          <div class="tip-title">计时收费规则</div>
          <ul class="tips">
            <li><b>营业时间</b>：每日 08:00–22:00，仅支持预订当天营业时段内的包厢（不可跨天）。</li>
            <li><b>计时起点</b>：到店核销开台才开始计时，按分钟累计，不足 1 分钟按 1 分钟计。</li>
            <li><b>分时价</b>：按闲时 / 忙时（工作日、周末分别配置）每小时单价折算到分钟，跨时段自动分段累加。</li>
            <li><b>包段价</b>：一口价含固定包段时长，超出部分按 30 分钟阶梯加收；起步价 / 最低消费按较高值计。</li>
            <li><b>结算</b>：退厢时生成分段账单，会员折扣、优惠券自动抵扣，订厢预付款多退少补；续时以 30 分钟为单位。</li>
          </ul>
        </div>
      </section>

      <!-- 我的订单 -->
      <section v-show="tab === 'orders'" class="tab-panel">
        <div v-if="mySessions.length" class="card live-card">
          <div class="card-title">正在计时 <span class="muted">按分钟实时计费 · 预估每 5 秒刷新，以退厢结账为准</span></div>
          <div v-for="s in mySessions" :key="s.id" class="session-card" :class="{ over: s.status === 5 }">
            <div class="session-top">
              <div>
                <b class="room-name">{{ s.roomName }}</b>
                <el-tag size="small" round :type="s.status === 5 ? 'danger' : s.status === 2 ? 'warning' : 'success'">{{ sessionLabel(s.status) }}</el-tag>
                <el-tag size="small" round effect="plain" type="info" style="margin-left:6px">{{ s.usePackage === 1 ? '包段价' : '分时价' }}</el-tag>
              </div>
              <div class="session-remain" :class="{ over: s.status === 5 }">{{ remainText(s) }}</div>
            </div>
            <div class="live-bill">
              <div class="lb-cell">
                <span>已用时长（自核销起）</span>
                <b class="lb-time">{{ elapsedClock(s) }}</b>
              </div>
              <div class="lb-cell fee">
                <span>当前预估费用</span>
                <b class="lb-fee">￥{{ estFee(s) }}</b>
                <em v-if="Number(estOf(s).overtimeMinutes) > 0">已超时 {{ estOf(s).overtimeMinutes }} 分钟 · 超时按阶梯加收</em>
                <em v-else-if="estOf(s).estimatedAt">按 {{ estOf(s).billingMinutes }} 分钟计费</em>
              </div>
            </div>
            <div class="seg-line" v-if="estOf(s).segments && estOf(s).segments.length">
              <span class="seg-label">计费明细</span>
              <span v-for="(seg, i) in estOf(s).segments" :key="i" class="seg-chip">{{ segType(seg.segmentType) }} {{ seg.durationMinutes }}分 ￥{{ money(seg.amount) }}</span>
              <span class="seg-total">原价 ￥{{ money(estOf(s).originalAmount) }}<template v-if="Number(estOf(s).memberDiscount) > 0"> · 会员优惠 -￥{{ money(estOf(s).memberDiscount) }}</template></span>
            </div>
            <el-progress :percentage="sessionProgress(s)" :stroke-width="8" :show-text="false"
              :color="s.status === 5 ? '#c74a4a' : '#2f9a86'" />
            <div class="session-meta">核销 {{ s.checkinTime.slice(5, 16) }} · 预计释放 {{ s.expectedReleaseTime.slice(5, 16) }}</div>
            <div class="session-actions">
              <el-button v-if="s.status === 1" size="small" round @click="toggleLeave(s, 'leave')">临时离场</el-button>
              <el-button v-if="s.status === 2" size="small" type="success" plain round @click="toggleLeave(s, 'return')">返回</el-button>
              <el-button size="small" round @click="doExtend(s, 30)">续 30 分钟</el-button>
              <el-button size="small" round @click="doExtend(s, 60)">续 1 小时</el-button>
              <el-button size="small" type="warning" round @click="openCheckout(s)">退厢结账</el-button>
            </div>
          </div>
        </div>

        <div class="card">
          <div class="card-title">我的订厢单
            <span class="flex">
              <span class="muted" style="font-weight:400">共 {{ bookingsPager.total }} 单</span>
              <el-button size="small" round @click="refreshOrders">刷新</el-button>
            </span>
          </div>
          <div v-if="!myBookings.length" class="empty-box">
            <p>还没有订厢记录</p>
            <el-button type="primary" round @click="switchTab('book')">去订包厢</el-button>
          </div>
          <div v-for="row in bookingsPager.rows" :key="row.id" class="order-card">
            <div class="order-head">
              <div><b class="room-name">{{ row.roomName }}</b><span class="order-time">{{ row.startTime.slice(5, 16) }} ~ {{ row.endTime.slice(5, 16) }}</span></div>
              <el-tag size="small" round :type="bookingTag(row.status)">{{ bookingStatus(row.status) }}</el-tag>
            </div>
            <div class="order-body">
              <span class="order-amount">￥{{ row.totalAmount }}</span>
              <span class="order-code" v-if="(row.status === 1 || row.status === 2) && row.entryCode">入场码 <b>{{ row.entryCode }}</b></span>
              <span class="muted" v-if="row.status === 4 && Number(row.refundAmount) > 0">已退 ￥{{ row.refundAmount }}</span>
              <span class="muted" v-else-if="row.status === 0 && Number(row.paidAmount) > 0">已付 ￥{{ row.paidAmount }}，需补差</span>
            </div>
            <div class="order-actions" v-if="row.status === 0 || row.status === 1">
              <template v-if="row.status === 0">
                <el-button size="small" type="primary" round @click="pay(row, 'WALLET')">余额支付</el-button>
                <el-button size="small" round @click="pay(row, 'ONLINE')">在线支付</el-button>
              </template>
              <el-button v-if="row.status === 1" size="small" type="primary" round @click="checkin(row)">到店核销（模拟扫码）</el-button>
              <el-button size="small" round @click="openReschedule(row)">改约</el-button>
              <el-button size="small" round plain type="danger" @click="cancel(row)">取消</el-button>
            </div>
          </div>
          <AppPager v-model:page="bookingsPager.page" v-model:size="bookingsPager.size" :total="bookingsPager.total" :page-sizes="[5, 10, 20]" />
        </div>

        <div class="card">
          <div class="card-title">我的账单 <span class="muted" style="font-weight:400">共 {{ billsPager.total }} 张</span></div>
          <div v-if="!myBills.length" class="empty-box small"><p>暂无账单</p></div>
          <div v-for="b in billsPager.rows" :key="b.id" class="bill-row">
            <div>
              <div class="bill-title">{{ b.roomName }} · 实付 ￥{{ b.paidAmount }}</div>
              <div class="muted">{{ b.billNo }} · {{ b.settledAt }}</div>
            </div>
            <el-button size="small" round @click="openBill(b)">查看明细</el-button>
          </div>
          <AppPager v-model:page="billsPager.page" v-model:size="billsPager.size" :total="billsPager.total" :page-sizes="[5, 10, 20]" />
        </div>
      </section>

      <!-- 我的存茶 -->
      <section v-show="tab === 'tea'" class="tab-panel">
        <div class="card">
          <div class="card-title">
            <span>我的存茶 <span class="muted" style="font-weight:400">共 {{ teaPager.total }} 罐</span></span>
            <span class="title-btns">
              <el-button size="small" type="primary" round @click="openStoreTea">+ 寄存茶叶</el-button>
              <el-button size="small" round @click="loadTea">刷新</el-button>
            </span>
          </div>
          <div v-if="!myTea.length" class="empty-box">
            <p>还没有寄存茶叶</p>
            <span class="muted">在线登记后自动分配罐号，到店把茶叶交给店员贴签即可</span>
            <div style="margin-top:12px"><el-button type="primary" round @click="openStoreTea">立即寄存</el-button></div>
          </div>
          <div v-for="t in teaPager.rows" :key="t.id" class="tea-item">
            <div class="tea-head">
              <div><b>{{ t.teaName }}</b><span class="tea-cat">{{ t.category }}</span></div>
              <el-tag size="small" round v-if="t.status !== 1" type="info">{{ t.status === 3 ? '已取回' : '已报损' }}</el-tag>
              <el-tag size="small" round v-else-if="t.daysLeft < 0" type="danger">已过期</el-tag>
              <el-tag size="small" round v-else-if="t.nearExpire" type="warning">临期 {{ t.daysLeft }} 天</el-tag>
              <el-tag size="small" round v-else type="success">在存</el-tag>
            </div>
            <div class="tea-amount"><b>{{ t.remainingGrams }}</b> 克<span class="muted"> / 入库 {{ t.totalGrams }} 克 · 罐号 {{ t.canNo }}</span></div>
            <div class="muted">寄存 {{ t.storageDate }} · 到期 {{ t.expireDate }}</div>
            <div class="tea-actions"><el-button size="small" round @click="openTeaUsages(t)">取用流水</el-button></div>
          </div>
          <AppPager v-model:page="teaPager.page" v-model:size="teaPager.size" :total="teaPager.total" :page-sizes="[5, 10, 20]" />
        </div>
      </section>

      <!-- 自助选茶 -->
      <section v-show="tab === 'teaMenu'" class="tab-panel">
        <div class="card">
          <div class="card-title">
            <span>店内选茶 <span class="muted" style="font-weight:400">店内茶叶存量实时可见 · 自助下单</span></span>
            <el-button size="small" round :loading="teaMenuLoading" @click="loadStoreTeaMenu">刷新</el-button>
          </div>
          <p class="muted st-tip">茶品按份选择（每份克数以茶品标注为准）；若您有正在使用的包厢，订单会自动送至包厢，否则请到前台自取。</p>
          <div v-if="!storeTeaItems.length && !teaMenuLoading" class="empty-box small"><p>暂无可选茶品</p></div>
          <div class="st-grid" v-else>
            <div v-for="it in storeTeaItems" :key="it.id" class="st-card" :class="{ soldout: it.stockStatus === 'SOLD_OUT' }">
              <div class="st-top">
                <div class="st-name"><b>{{ it.teaName }}</b><span class="st-cat">{{ it.category }}</span></div>
                <span class="st-tag" :class="it.stockStatus">{{ it.stockStatus === 'SOLD_OUT' ? '已售罄' : it.stockStatus === 'LOW' ? '库存紧张' : '库存充足' }}</span>
              </div>
              <div class="st-desc">{{ it.description || '—' }}</div>
              <div class="st-stockline">
                <span>店内余量 <b>{{ Number(it.stockGrams).toFixed(0) }}</b> 克</span>
                <span class="muted">约 {{ it.servings }} 份可售</span>
              </div>
              <div class="st-bar"><span :style="{ width: stockBarWidth(it) + '%' }" :class="it.stockStatus"></span></div>
              <div class="st-foot">
                <span class="st-price">￥{{ Number(it.price).toFixed(2) }}<i>/份 · {{ Number(it.servingGrams) }} 克</i></span>
                <el-button size="small" type="primary" round :disabled="it.servings <= 0" @click="openTeaOrder(it)">选它</el-button>
              </div>
            </div>
          </div>
        </div>

        <div class="card">
          <div class="card-title">我的选茶订单
            <span class="flex">
              <span class="muted" style="font-weight:400">共 {{ storeTeaOrderPager.total }} 单</span>
              <el-button size="small" round @click="loadMyTeaOrders">刷新</el-button>
            </span>
          </div>
          <div v-if="!myTeaOrders.length" class="empty-box small"><p>还没有选茶订单</p></div>
          <div v-for="o in storeTeaOrderPager.rows" :key="o.id" class="to-card">
            <div class="to-head">
              <div><b>{{ o.itemName }}</b><span class="muted"> × {{ o.qty }} 份（{{ Number(o.grams).toFixed(0) }} 克）</span></div>
              <el-tag size="small" round :type="teaOrderTag(o.status)">{{ teaOrderStatus(o.status) }}</el-tag>
            </div>
            <div class="to-meta">
              <span>￥{{ Number(o.totalAmount).toFixed(2) }} · {{ o.payMethod === 2 ? '余额支付' : '在线支付' }}</span>
              <span>{{ o.roomName ? '送至包厢 · ' + o.roomName : '到店自取' }}</span>
            </div>
            <div class="to-foot">
              <span class="muted">{{ o.orderNo }} · {{ (o.createdAt || '').slice(5, 16) }}<span v-if="o.remark"> · {{ o.remark }}</span></span>
              <el-button v-if="o.status === 1" size="small" round plain type="danger" @click="cancelTeaOrder(o)">取消订单</el-button>
            </div>
          </div>
          <AppPager v-model:page="storeTeaOrderPager.page" v-model:size="storeTeaOrderPager.size" :total="storeTeaOrderPager.total" :page-sizes="[5, 10, 20]" />
        </div>
      </section>
    </main>

    <!-- 预订确认 -->
    <el-dialog v-model="bookVisible" :title="'预订 · ' + (bookRoom?.roomName || '')" width="500px" align-center>
      <div class="book-dialog">
        <div class="book-line"><span class="muted">到店时段</span><b>{{ range?.[0]?.slice(0, 16) }} ~ {{ range?.[1]?.slice(0, 16) }}</b></div>
        <div class="book-line"><span class="muted">包厢信息</span><span>{{ bookRoom?.roomType }} · 可坐 {{ bookRoom?.capacity }} 人</span></div>
        <div class="muted plan-tip">选择计费方式（已按你的会员折扣计算）</div>
        <div class="plan-grid" v-if="quoteTime">
          <button type="button" class="plan-card" :class="{ active: !bookUsePkg }" @click="bookUsePkg = false">
            <div class="plan-head">
              <span class="plan-name">按分时计费</span>
              <el-tag v-if="planBadge.time" size="small" type="success" round effect="dark">更省</el-tag>
            </div>
            <div class="plan-price"><i>￥</i>{{ money(quoteTime.payableAmount) }}</div>
            <div class="plan-sub">{{ planSub(quoteTime, 'time') }}</div>
          </button>
          <button v-if="pkgAvailable" type="button" class="plan-card" :class="{ active: bookUsePkg }" @click="bookUsePkg = true">
            <div class="plan-head">
              <span class="plan-name">使用包段价</span>
              <el-tag v-if="planBadge.pkg" size="small" type="success" round effect="dark">更省</el-tag>
            </div>
            <div class="plan-price"><i>￥</i>{{ money(quotePkg.payableAmount) }}</div>
            <div class="plan-sub">{{ planSub(quotePkg, 'pkg') }}</div>
          </button>
        </div>
        <div v-else-if="quoteLoading" class="muted">正在计算分时价与包段价…</div>
        <div v-else class="muted">暂时无法获取报价，请关闭后重试</div>
        <div v-if="quoteTime && !pkgAvailable" class="muted plan-note">该包厢暂未配置包段价，仅按分时计费。</div>
        <div v-if="quote" class="quote-box">
          <div class="quote-total">{{ bookUsePkg ? '包段' : '分时' }}明细
            <span v-if="quote.memberDiscount > 0" class="muted">原价 ￥{{ money(quote.originalAmount) }}，会员优惠 -￥{{ money(quote.memberDiscount) }}</span>
          </div>
          <div class="quote-seg" v-for="(s, i) in quote.segments" :key="i">
            <span>{{ segType(s.segmentType) }} · {{ s.durationMinutes }} 分钟</span><span>￥{{ money(s.amount) }}</span>
          </div>
          <div class="quote-foot">应付 <b>￥{{ money(quote.payableAmount) }}</b></div>
        </div>
      </div>
      <template #footer>
        <el-button round @click="bookVisible = false">再看看</el-button>
        <el-button type="primary" round :loading="booking" @click="createBooking">确认预订</el-button>
      </template>
    </el-dialog>

    <!-- 退厢结账 -->
    <el-dialog v-model="checkoutVisible" title="退厢结账" width="470px" align-center>
      <div class="book-dialog">
        <div class="book-line"><span class="muted">当前包厢</span><b>{{ checkoutSession?.roomName }}</b></div>
        <div class="book-line"><span class="muted">核销时间</span><span>{{ checkoutSession?.checkinTime }}</span></div>
        <div class="field-block">
          <label>离场日期与时间</label>
          <DateTimeField v-model="checkoutForm.endTime" />
        </div>
        <div class="est-box" v-if="checkoutEst">
          <div class="est-main"><span>按此离场时间预估应付</span><b>￥{{ money(checkoutEst.payableAmount) }}</b></div>
          <div class="est-sub">已用 {{ checkoutEst.elapsedMinutes }} 分钟（当前包厢计费 {{ checkoutEst.billingMinutes }} 分钟<template v-if="Number(checkoutEst.overtimeMinutes) > 0"> · 超时 {{ checkoutEst.overtimeMinutes }} 分钟</template>）</div>
          <div class="est-segs"><span v-for="(seg, i) in checkoutEst.segments" :key="i" class="seg-chip">{{ segType(seg.segmentType) }} {{ seg.durationMinutes }}分 ￥{{ money(seg.amount) }}</span></div>
          <div class="est-sub">原价 ￥{{ money(checkoutEst.originalAmount) }}<template v-if="Number(checkoutEst.memberDiscount) > 0"> · 会员优惠 -￥{{ money(checkoutEst.memberDiscount) }}</template>；未含优惠券，预付 ￥{{ money(checkoutEst.prepaidAmount) }} 可抵扣，以最终账单为准</div>
        </div>
        <div class="field-block">
          <label>支付方式</label>
          <el-radio-group v-model="checkoutForm.payMethod" class="pay-group">
            <el-radio value="WALLET" border>储值余额</el-radio>
            <el-radio value="ONLINE" border>在线支付（模拟）</el-radio>
          </el-radio-group>
        </div>
        <div class="field-block">
          <label>优惠券</label>
          <el-select v-model="checkoutForm.couponId" clearable placeholder="不使用优惠券（可选）" style="width:100%">
            <el-option v-for="c in usableCoupons" :key="c.id" :label="couponLabel(c)" :value="c.id" />
          </el-select>
        </div>
        <p class="muted">结算时已付的订厢预付款会自动抵扣，多退少补。</p>
      </div>
      <template #footer>
        <el-button round @click="checkoutVisible = false">取消</el-button>
        <el-button type="warning" round @click="doCheckout">确认结账</el-button>
      </template>
    </el-dialog>

    <!-- 优惠券 -->
    <el-dialog v-model="couponVisible" title="我的优惠券" width="560px" align-center>
      <div v-if="!myCoupons.length" class="empty-box small"><p>暂无优惠券</p></div>
      <div v-for="c in couponsPager.rows" :key="c.id" class="coupon-card" :class="{ disabled: c.status !== 0 }">
        <div class="coupon-left">
          <div class="coupon-face">{{ c.discountType === 2 ? (Number(c.faceValue) * 10).toFixed(1) + '折' : '￥' + c.faceValue }}</div>
          <div class="coupon-cond">满 {{ c.minAmount }} 可用</div>
        </div>
        <div class="coupon-right">
          <div class="coupon-name">{{ c.couponName }}</div>
          <div class="muted">有效期 {{ c.validFrom.slice(0, 10) }} ~ {{ c.validTo.slice(0, 10) }}</div>
          <el-tag size="small" round :type="c.status === 0 ? 'success' : 'info'" style="margin-top: 6px">{{ c.status === 0 ? '可使用' : c.status === 1 ? '已使用' : '已过期' }}</el-tag>
        </div>
      </div>
      <AppPager v-model:page="couponsPager.page" v-model:size="couponsPager.size" :total="couponsPager.total" :page-sizes="[5, 10, 20]" />
    </el-dialog>

    <!-- 余额流水 -->
    <el-dialog v-model="txnVisible" title="储值流水" width="660px" align-center>
      <el-table :data="txnsPager.rows" size="small" border empty-text="暂无流水">
        <el-table-column label="时间" prop="createdAt" width="150" />
        <el-table-column label="类型" width="70">
          <template #default="{ row }">{{ ({ 1: '充值', 2: '赠送', 3: '消费', 4: '退款' }[row.txnType]) }}</template>
        </el-table-column>
        <el-table-column label="本金" prop="amount" width="80" align="right" />
        <el-table-column label="赠送" prop="giftAmount" width="80" align="right" />
        <el-table-column label="本金余额" prop="principalAfter" width="90" align="right" />
        <el-table-column label="赠送余额" prop="giftAfter" width="90" align="right" />
        <el-table-column label="备注" prop="remark" min-width="120" />
      </el-table>
      <AppPager v-model:page="txnsPager.page" v-model:size="txnsPager.size" :total="txnsPager.total" :page-sizes="[5, 10, 20]" />
    </el-dialog>

    <!-- 改约 -->
    <el-dialog v-model="rescheduleVisible" title="改约" width="500px" align-center>
      <div class="book-dialog">
        <div class="book-line"><span class="muted">原时段</span><span>{{ rescheduleRow?.startTime.slice(0, 16) }} ~ {{ rescheduleRow?.endTime.slice(0, 16) }}</span></div>
        <div class="field-block">
          <label>改约包厢</label>
          <el-select v-model="rescheduleForm.roomId" style="width:100%">
            <el-option v-for="r in rooms" :key="r.id" :label="r.roomName + '（' + r.roomType + '）'" :value="r.id" :disabled="r.status === 3" />
          </el-select>
        </div>
        <div class="field-block">
          <label>新的日期与时间</label>
          <DateTimeRange v-model="rescheduleForm.range" />
        </div>
        <p class="muted">改约后按新时段重新计价，多退少补；已核销订单不可改约。</p>
      </div>
      <template #footer>
        <el-button round @click="rescheduleVisible = false">取消</el-button>
        <el-button type="primary" round @click="doReschedule">确认改约</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="usagesVisible" :title="'取用流水 · ' + (usageTarget?.teaName || '')" width="620px" align-center>
      <el-table :data="usagesPager.rows" size="small" border empty-text="暂无取用记录">
        <el-table-column label="时间" prop="usedAt" width="150" />
        <el-table-column label="变动克数" prop="grams" width="90" align="right" />
        <el-table-column label="经办人" prop="operatorName" width="90" />
        <el-table-column label="备注" prop="remark" min-width="140" />
      </el-table>
      <AppPager v-model:page="usagesPager.page" v-model:size="usagesPager.size" :total="usagesPager.total" :page-sizes="[5, 10, 20]" />
    </el-dialog>

    <!-- 自助充值 -->
    <el-dialog v-model="rechargeVisible" title="账户充值" width="480px" align-center>
      <div class="recharge-top" v-if="member">
        <span>当前本金余额 <b>￥{{ Number(member.principalBalance).toFixed(2) }}</b></span>
        <span>赠送余额 <b>￥{{ Number(member.giftBalance).toFixed(2) }}</b></span>
      </div>
      <div class="pkg-grid">
        <button v-for="p in rechargePackages" :key="p.amount" type="button" class="pkg-card"
          :class="{ active: Number(rechargeForm.amount) === Number(p.amount) }" @click="rechargeForm.amount = String(Number(p.amount))">
          <span class="pkg-tag" v-if="p.tag">{{ p.tag }}</span>
          <span class="pkg-amount">￥{{ Number(p.amount) }}</span>
          <span class="pkg-gift">{{ Number(p.gift) > 0 ? '赠 ￥' + Number(p.gift) : '无赠送' }}</span>
        </button>
      </div>
      <div class="field-block mt12">
        <label>或输入自定义金额（元）</label>
        <el-input v-model="rechargeForm.amount" placeholder="请输入充值金额，最低 1 元" inputmode="decimal" />
      </div>
      <div class="field-block mt12">
        <label>支付方式</label>
        <el-radio-group v-model="rechargeForm.payMethod" class="pay-group">
          <el-radio value="ONLINE" border>在线支付（演示模拟）</el-radio>
        </el-radio-group>
      </div>
      <div class="recharge-sum">
        <span>应付 <b>￥{{ rechargeAmount }}</b></span>
        <span>到账 <b>￥{{ rechargeTotal }}</b><span class="muted" v-if="rechargeGift > 0">（含赠送 ￥{{ rechargeGift }}）</span></span>
      </div>
      <p class="muted mt8">赠送金额有效期 12 个月；充值送活动：充 200 送 20、充 500 送 50、充 1000 送 120、充 2000 送 300，其他金额无赠送。</p>
      <template #footer>
        <el-button round @click="rechargeVisible = false">取消</el-button>
        <el-button type="primary" round :loading="recharging" @click="doRecharge">确认充值</el-button>
      </template>
    </el-dialog>

    <!-- 自助寄存茶叶 -->
    <el-dialog v-model="storeTeaVisible" title="寄存茶叶" width="500px" align-center>
      <div class="tea-form">
        <div class="field-block">
          <label>茶叶名称</label>
          <el-input v-model="storeTeaForm.teaName" placeholder="如 武夷水仙" maxlength="30" show-word-limit />
        </div>
        <div class="field-block">
          <label>品类</label>
          <el-select v-model="storeTeaForm.category" filterable allow-create default-first-option placeholder="选择或输入品类" style="width:100%">
            <el-option v-for="c in teaCategories" :key="c" :label="c" :value="c" />
          </el-select>
        </div>
        <div class="field-block">
          <label>重量（克）</label>
          <el-input v-model="storeTeaForm.totalGrams" placeholder="如 100" inputmode="decimal" />
        </div>
        <div class="field-block">
          <label>寄存日期</label>
          <el-date-picker v-model="storeTeaForm.storageDate" type="date" value-format="YYYY-MM-DD" format="YYYY-MM-DD"
            :clearable="false" placeholder="选择日期" style="width:100%" />
        </div>
        <div class="field-block">
          <label>保质期</label>
          <el-select v-model="storeTeaForm.shelfPreset" style="width:100%">
            <el-option :value="180" label="180 天（约半年）" />
            <el-option :value="365" label="365 天（一年）" />
            <el-option :value="730" label="730 天（两年）" />
            <el-option :value="0" label="自定义天数" />
          </el-select>
          <el-input v-if="storeTeaForm.shelfPreset === 0" v-model="storeTeaForm.shelfCustom"
            placeholder="请输入保质期天数（1~3650）" style="margin-top:8px" inputmode="numeric" />
        </div>
        <div class="field-block">
          <label>备注</label>
          <el-input v-model="storeTeaForm.remark" placeholder="选填，如 冲泡建议" maxlength="100" />
        </div>
        <div class="hint-box">提交后系统自动分配罐号并计算到期日期，到期前 30 天会发消息提醒您取用或续存。</div>
      </div>
      <template #footer>
        <el-button round @click="storeTeaVisible = false">取消</el-button>
        <el-button type="primary" round :loading="storingTea" @click="doStoreTea">确认寄存</el-button>
      </template>
    </el-dialog>

    <!-- 自助选茶下单 -->
    <el-dialog v-model="teaOrderVisible" :title="'选茶 · ' + (teaOrderItem?.teaName || '')" width="480px" align-center>
      <div v-if="teaOrderItem" class="tea-order-dialog">
        <div class="book-line"><span class="muted">茶品信息</span><span>{{ teaOrderItem.category }} · ￥{{ Number(teaOrderItem.price).toFixed(2) }}/份 · {{ Number(teaOrderItem.servingGrams) }} 克/份</span></div>
        <div class="book-line"><span class="muted">店内余量</span><b>{{ Number(teaOrderItem.stockGrams).toFixed(0) }} 克（约 {{ teaOrderItem.servings }} 份）</b></div>
        <div class="book-line"><span class="muted">选择份数</span>
          <el-input-number v-model="teaOrderForm.qty" :min="1" :max="Math.min(10, Math.max(1, teaOrderItem.servings))" size="small" />
        </div>
        <div class="book-line"><span class="muted">支付方式</span>
          <el-radio-group v-model="teaOrderForm.payMethod">
            <el-radio-button value="WALLET">余额支付</el-radio-button>
            <el-radio-button value="ONLINE">在线支付</el-radio-button>
          </el-radio-group>
        </div>
        <div class="book-line"><span class="muted">备注</span><el-input v-model="teaOrderForm.remark" maxlength="100" placeholder="选填，如：少放茶叶" style="max-width:220px" /></div>
        <div class="tea-order-total">合计 <b>￥{{ teaOrderTotal }}</b>
          <span class="muted" v-if="teaOrderForm.payMethod === 'WALLET'">（当前余额 ￥{{ walletTotal }}，优先抵扣赠送金额）</span>
        </div>
        <p class="muted tea-order-note" v-if="activeSessionRoom">当前有在用包厢「{{ activeSessionRoom }}」，出茶后送至包厢；否则到前台自取。</p>
        <p class="muted tea-order-note" v-else>当前无在用包厢，下单后请到前台取茶。</p>
      </div>
      <template #footer>
        <el-button round @click="teaOrderVisible = false">再看看</el-button>
        <el-button type="primary" round :loading="teaOrdering" @click="submitTeaOrder">确认下单</el-button>
      </template>
    </el-dialog>

    <ChangePasswordDialog v-model="changePwdVisible" />
    <BillDialog v-model="billVisible" :bill="currentBill" />
  </div>
</template>

<script setup>
import { reactive, ref, computed, watch, onMounted, onBeforeUnmount } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import api from '../api'
import BillDialog from '../components/BillDialog.vue'
import NotificationBell from '../components/NotificationBell.vue'
import BookingStepper from '../components/BookingStepper.vue'
import DateTimeField from '../components/DateTimeField.vue'
import DateTimeRange from '../components/DateTimeRange.vue'
import { defaultRange, nowStr, parseLocal } from '../utils/datetime'
import AppPager from '../components/AppPager.vue'
import ChangePasswordDialog from '../components/ChangePasswordDialog.vue'
import { usePager } from '../utils/usePager'

const router = useRouter()
const route = useRoute()
const tab = ref('book')
const changePwdVisible = ref(false)
const storeStatus = ref({ open: true, resting: false, reason: '', hoursText: '每日 08:00–22:00' })
const member = ref(null)
const range = ref(defaultRange(2))
const rooms = ref([])
const myCoupons = ref([])

const sessionLabel = s => ({ 1: '使用中', 2: '临时离场', 3: '待结算', 4: '已结算', 5: '已超时' }[s] || '—')
const bookingStatus = s => ({ 0: '待支付', 1: '已支付', 2: '已核销', 3: '已完成', 4: '已取消', 5: '已爽约' }[s] || '—')
const bookingTag = s => ({ 0: 'warning', 1: 'primary', 2: 'success', 3: 'success', 4: 'info', 5: 'danger' }[s] || 'info')
const segType = t => ({ 1: '分时', 2: '包段', 3: '阶梯', 4: '起步补差', 5: '换厢结转' }[t] || t)
const couponLabel = c => `${c.couponName}（${c.discountType === 2 ? (Number(c.faceValue) * 10).toFixed(1) + '折' : '减' + c.faceValue + '元'}，满${c.minAmount}可用）`
const isCouponUsable = c => {
  if (c.status !== 0) return false
  const now = new Date()
  return parseLocal(c.validFrom) <= now && parseLocal(c.validTo) >= now
}
const usableCoupons = computed(() => myCoupons.value.filter(isCouponUsable))

const myBookings = ref([]), mySessions = ref([]), myBills = ref([]), myTea = ref([])
const pendingCount = computed(() => myBookings.value.filter(b => b.status === 0 || b.status === 1).length)

async function loadMember() { try { member.value = await api.get('/members/me') } catch (e) {} }
async function loadBookings() { try { myBookings.value = await api.get('/bookings') } catch (e) {} }
async function loadSessions() { try { mySessions.value = await api.get('/sessions/active'); await loadSessionEstimates() } catch (e) {} }
async function loadBills() { try { myBills.value = await api.get('/bills') } catch (e) {} }
async function loadTea() { try { myTea.value = await api.get('/tea') } catch (e) {} }
async function loadRooms() { try { rooms.value = await api.get('/rooms') } catch (e) {} }
async function loadStoreStatus() {
  try { storeStatus.value = await api.get('/store/status', { silent: true }) } catch (e) {}
}
async function loadCoupons() { try { myCoupons.value = await api.get('/coupons/me') } catch (e) {} }
// ---- 自助选茶 ----
const storeTeaItems = ref([]), teaMenuLoading = ref(false), myTeaOrders = ref([])
async function loadStoreTeaMenu() {
  teaMenuLoading.value = true
  try { storeTeaItems.value = await api.get('/store-tea/items') } catch (e) {} finally { teaMenuLoading.value = false }
}
async function loadMyTeaOrders() { try { myTeaOrders.value = await api.get('/store-tea/orders') } catch (e) { myTeaOrders.value = [] } }
const teaOrderStatus = s => ({ 1: '待出茶', 2: '已出茶', 3: '已取消' }[s] || '—')
const teaOrderTag = s => ({ 1: 'warning', 2: 'success', 3: 'info' }[s] || 'info')
const stockBarWidth = it => Math.max(3, Math.min(100, Math.round(Number(it.stockGrams || 0) / 4)))
const activeSessionRoom = computed(() => (mySessions.value.find(s => s.status === 1 || s.status === 2) || {}).roomName || '')
const walletTotal = computed(() => (Number(member.value?.principalBalance || 0) + Number(member.value?.giftBalance || 0)).toFixed(2))
const teaOrderVisible = ref(false), teaOrderItem = ref(null), teaOrdering = ref(false)
const teaOrderForm = reactive({ qty: 1, payMethod: 'WALLET', remark: '' })
const teaOrderTotal = computed(() => (Number(teaOrderItem.value?.price || 0) * Number(teaOrderForm.qty || 0)).toFixed(2))
function openTeaOrder(it) {
  if (it.servings <= 0) return ElMessage.warning('该茶品已售罄')
  teaOrderItem.value = it
  teaOrderForm.qty = 1; teaOrderForm.payMethod = 'WALLET'; teaOrderForm.remark = ''
  teaOrderVisible.value = true
}
async function submitTeaOrder() {
  if (!teaOrderItem.value) return
  teaOrdering.value = true
  try {
    await api.post('/store-tea/orders', {
      itemId: teaOrderItem.value.id, qty: teaOrderForm.qty, payMethod: teaOrderForm.payMethod,
      remark: teaOrderForm.remark.trim() || undefined
    })
    ElMessage.success('选茶成功，店员出茶后会通知您')
    teaOrderVisible.value = false
    await Promise.all([loadStoreTeaMenu(), loadMyTeaOrders(), loadMember()])
  } finally { teaOrdering.value = false }
}
async function cancelTeaOrder(o) {
  await ElMessageBox.confirm(`确认取消「${o.itemName}」×${o.qty} 份的选茶订单？${o.payMethod === 2 ? '实付金额将退回储值本金。' : '在线支付金额将原路退回（演示）。'}`, '取消选茶订单', { type: 'warning' })
  await api.post(`/store-tea/orders/${o.id}/cancel`)
  ElMessage.success('订单已取消，库存已退回')
  await Promise.all([loadStoreTeaMenu(), loadMyTeaOrders(), loadMember()])
}
async function loadAll() { await Promise.all([loadMember(), loadBookings(), loadSessions(), loadBills()]) }
async function refreshOrders() { await Promise.all([loadBookings(), loadSessions(), loadBills()]) }

function switchTab(name) {
  tab.value = name
  if (name === 'orders') refreshOrders()
  if (name === 'tea') loadTea()
  if (name === 'teaMenu') { loadStoreTeaMenu(); loadMyTeaOrders() }
}

// ---- 实时计时显示 ----
const nowTick = ref(Date.now())
let tickTimer = null
let estTimer = null
function remainText(s) {
  const end = parseLocal(s.expectedReleaseTime)
  if (!end) return ''
  const diff = Math.round((end.getTime() - nowTick.value) / 60000)
  if (diff > 0) {
    const h = Math.floor(diff / 60), m = diff % 60
    return '剩余 ' + (h ? h + ' 小时 ' : '') + m + ' 分钟'
  }
  return '已超时 ' + Math.abs(diff) + ' 分钟'
}
function sessionProgress(s) {
  const a = parseLocal(s.checkinTime), b = parseLocal(s.expectedReleaseTime)
  if (!a || !b || b <= a) return 0
  const pct = ((nowTick.value - a.getTime()) / (b.getTime() - a.getTime())) * 100
  return Math.max(0, Math.min(100, Math.round(pct)))
}

// ---- 计时收费：实时预估（与后端退厢结算同一套口径） ----
const sessionEst = ref({})
const estOf = s => sessionEst.value[s.id] || {}
const estFee = s => { const e = sessionEst.value[s.id]; return e ? money(e.payableAmount) : '—' }
async function loadSessionEstimates() {
  const list = mySessions.value || []
  if (!list.length) { sessionEst.value = {}; return }
  const next = {}
  await Promise.all(list.map(async s => {
    try { next[s.id] = await api.get(`/sessions/${s.id}/estimate`, { silent: true }) } catch (e) { /* 忽略单次预估失败 */ }
  }))
  sessionEst.value = next
}
// 已用时长（自核销起）每秒跳动的时钟
function elapsedClock(s) {
  const a = parseLocal(s.checkinTime)
  if (!a) return '00:00:00'
  const total = Math.max(0, Math.floor((nowTick.value - a.getTime()) / 1000))
  const h = String(Math.floor(total / 3600)).padStart(2, '0')
  const m = String(Math.floor((total % 3600) / 60)).padStart(2, '0')
  const sec = String(total % 60).padStart(2, '0')
  return h === '00' ? `${m}:${sec}` : `${h}:${m}:${sec}`
}

// ---- 查询可订 ----
const searched = ref(false), searching = ref(false), availRooms = ref([])
async function searchRooms() {
  if (storeStatus.value.resting) return ElMessage.warning('店铺当前停业中，暂停预订，恢复营业后再来吧')
  if (!range.value || range.value.length !== 2) return ElMessage.warning('请先选择日期和起止时间')
  searching.value = true
  try {
    availRooms.value = await api.get('/bookings/available', { params: { start: range.value[0], end: range.value[1] } })
    searched.value = true
    loadRecommendations(range.value[0])
  } finally { searching.value = false }
}

// ---- 智能推荐 ----
const rec = ref(null), recLoading = ref(false)
const recommendedIds = computed(() => (rec.value?.items || []).map(x => x.roomId))
async function loadRecommendations(startTime) {
  recLoading.value = true
  try {
    const params = { limit: 3 }
    if (startTime) params.startTime = startTime
    rec.value = await api.get('/recommendations/rooms', { params, silent: true })
  } catch (e) { /* 推荐失败不影响正常订厢 */ }
  finally { recLoading.value = false }
}
function bookRecommended(item) {
  openBook({
    id: item.roomId, roomNo: item.roomNo, roomName: item.roomName,
    roomType: item.roomType, capacity: item.capacity, equipment: item.equipment, status: item.status
  })
}

// ---- 预订 ----
const bookVisible = ref(false), bookRoom = ref(null), bookUsePkg = ref(false), booking = ref(false)
const quoteTime = ref(null), quotePkg = ref(null), quoteLoading = ref(false)
const quote = computed(() => (bookUsePkg.value ? quotePkg.value : quoteTime.value))
const pkgAvailable = computed(() => !!(quotePkg.value && quotePkg.value.packageUsed))
const cheaperPlan = computed(() => {
  if (!quoteTime.value || !pkgAvailable.value) return null
  const a = Number(quoteTime.value.payableAmount), b = Number(quotePkg.value.payableAmount)
  return b < a ? 'pkg' : a < b ? 'time' : null
})
const planBadge = computed(() => ({ time: cheaperPlan.value === 'time', pkg: cheaperPlan.value === 'pkg' }))
const money = v => Number(v ?? 0).toFixed(2)
function planSub(q, mode) {
  if (!q) return ''
  if (mode === 'pkg') return '包段时长内一口价，超出按阶梯加收'
  return q.memberDiscount > 0 ? `原价 ￥${money(q.originalAmount)}，会员优惠 -￥${money(q.memberDiscount)}` : `原价 ￥${money(q.originalAmount)}，按闲时/忙时单价分段计算`
}
async function doQuote() {
  if (!bookRoom.value || !range.value || range.value.length !== 2) return
  const base = { roomId: bookRoom.value.id, startTime: range.value[0], endTime: range.value[1] }
  quoteLoading.value = true
  try {
    const [t, p] = await Promise.all([
      api.post('/bookings/quote', { ...base, usePackage: false }),
      api.post('/bookings/quote', { ...base, usePackage: true }).catch(() => null)
    ])
    quoteTime.value = t
    quotePkg.value = p
    // 默认选中更省的一种计费方式
    bookUsePkg.value = !!(p && p.packageUsed && Number(p.payableAmount) < Number(t.payableAmount))
  } catch (e) {
    quoteTime.value = null; quotePkg.value = null
  } finally { quoteLoading.value = false }
}
function openBook(room) {
  if (storeStatus.value.resting) return ElMessage.warning('店铺当前停业中，暂停预订，恢复营业后再来吧')
  bookRoom.value = room; bookUsePkg.value = false
  quoteTime.value = null; quotePkg.value = null
  bookVisible.value = true
  doQuote()
}
async function createBooking() {
  if (storeStatus.value.resting) return ElMessage.warning('店铺当前停业中，暂停预订，恢复营业后再来吧')
  booking.value = true
  try {
    const res = await api.post('/bookings', {
      roomId: bookRoom.value.id, startTime: range.value[0], endTime: range.value[1], usePackage: bookUsePkg.value
    })
    ElMessage.success(`预订成功！应付 ￥${res.totalAmount}，入场码 ${res.entryCode}`)
    bookVisible.value = false
    switchTab('orders')
  } finally { booking.value = false }
}

// ---- 订单操作 ----
async function pay(row, payMethod) {
  await api.post(`/bookings/${row.id}/pay`, { payMethod })
  ElMessage.success('支付成功'); await refreshOrders(); await loadMember()
}
async function cancel(row) {
  await ElMessageBox.confirm('确认取消该订厢？将按距离开场时间执行退改规则。', '取消订厢', { type: 'warning' })
  const res = await api.post(`/bookings/${row.id}/cancel`, { reason: '顾客取消' })
  ElMessage.success(`已取消，退款 ￥${res.refundAmount}`); await refreshOrders(); await loadMember()
}
async function checkin(row) {
  await ElMessageBox.confirm('模拟到店扫码核销，核销后立即开始计时。', '到店核销', { type: 'info' })
  await api.post('/sessions/checkin', { bookingId: row.id, checkinTime: nowStr() })
  ElMessage.success('核销成功，已开始计时'); await refreshOrders()
}

// ---- 使用中操作 ----
async function doExtend(s, minutes) {
  await api.post(`/sessions/${s.id}/extend`, { minutes })
  ElMessage.success('续时成功'); await loadSessions()
}
async function toggleLeave(s, action) {
  await api.post(`/sessions/${s.id}/${action}`)
  ElMessage.success(action === 'leave' ? '已登记临时离场，计时继续' : '已返回，继续计时')
  await loadSessions()
}

// ---- 退厢结账 ----
const checkoutVisible = ref(false), checkoutSession = ref(null), checkoutEst = ref(null)
const checkoutForm = reactive({ endTime: '', payMethod: 'WALLET', couponId: null })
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
watch(() => checkoutForm.endTime, () => { if (checkoutVisible.value) loadCheckoutEstimate() })
async function openCheckout(s) {
  checkoutSession.value = s
  Object.assign(checkoutForm, { endTime: nowStr(), payMethod: 'WALLET', couponId: null })
  checkoutEst.value = null
  await loadCoupons()
  checkoutVisible.value = true
  loadCheckoutEstimate()
}
const billVisible = ref(false), currentBill = ref(null)
async function doCheckout() {
  const res = await api.post(`/sessions/${checkoutSession.value.id}/checkout`, {
    endTime: checkoutForm.endTime, payMethod: checkoutForm.payMethod, couponId: checkoutForm.couponId || null
  })
  ElMessage.success(`结账成功，实付 ￥${res.paidAmount}`)
  checkoutVisible.value = false
  currentBill.value = res; billVisible.value = true
  await loadAll(); await loadCoupons()
}
async function openBill(row) { currentBill.value = await api.get(`/bills/${row.id}`); billVisible.value = true }

// ---- 优惠券 / 流水 ----
const couponVisible = ref(false)
async function openMyCoupons() { await loadCoupons(); couponsPager.page = 1; couponVisible.value = true }
const txnVisible = ref(false), myTxns = ref([])
async function openMyTxns() { myTxns.value = await api.get('/members/me/transactions'); txnsPager.page = 1; txnVisible.value = true }

// ---- 改约 ----
const rescheduleVisible = ref(false), rescheduleRow = ref(null)
const rescheduleForm = reactive({ roomId: null, range: [] })
function openReschedule(row) {
  rescheduleRow.value = row; rescheduleForm.roomId = row.roomId
  rescheduleForm.range = [row.startTime, row.endTime]; rescheduleVisible.value = true
}
async function doReschedule() {
  if (!rescheduleForm.range || rescheduleForm.range.length !== 2) return ElMessage.warning('请选择新的日期与时间')
  const res = await api.post(`/bookings/${rescheduleRow.value.id}/reschedule`, {
    roomId: rescheduleForm.roomId, startTime: rescheduleForm.range[0], endTime: rescheduleForm.range[1]
  })
  ElMessage.success('改约成功：' + res.message)
  rescheduleVisible.value = false
  await refreshOrders()
}

// ---- 存茶 ----
const usagesVisible = ref(false), usageTarget = ref(null), usageList = ref([])
async function openTeaUsages(t) { usageTarget.value = t; usageList.value = await api.get(`/tea/${t.id}/usages`); usagesPager.page = 1; usagesVisible.value = true }

// ---- 列表分页 ----
const bookingsPager = usePager(myBookings, 5)
const billsPager = usePager(myBills, 5)
const storeTeaOrderPager = usePager(myTeaOrders, 5)
const teaPager = usePager(myTea, 5)
const couponsPager = usePager(myCoupons, 5)
const txnsPager = usePager(myTxns, 5)
const usagesPager = usePager(usageList, 5)

// ---- 自助充值 ----
const rechargeVisible = ref(false), recharging = ref(false)
const rechargePackages = ref([
  { amount: '200.00', gift: '20.00', tag: '' },
  { amount: '500.00', gift: '50.00', tag: '热门' },
  { amount: '1000.00', gift: '120.00', tag: '超值' },
  { amount: '2000.00', gift: '300.00', tag: '尊享' }
])
const rechargeForm = reactive({ amount: '', payMethod: 'ONLINE' })
const rechargeNum = computed(() => { const n = Number(rechargeForm.amount); return Number.isFinite(n) && n > 0 ? n : 0 })
const rechargeAmount = computed(() => rechargeNum.value.toFixed(2))
const rechargeGift = computed(() => {
  const n = rechargeNum.value
  const hit = rechargePackages.value.find(p => Number(p.amount) === n)
  return hit ? Number(hit.gift) : 0
})
const rechargeTotal = computed(() => (rechargeNum.value + rechargeGift.value).toFixed(2))
async function loadPackages() {
  try {
    const list = await api.get('/members/recharge-packages')
    if (Array.isArray(list) && list.length) rechargePackages.value = list
  } catch (e) {}
}
async function openRecharge() {
  await loadPackages()
  rechargeForm.amount = ''
  rechargeForm.payMethod = 'ONLINE'
  rechargeVisible.value = true
}
async function doRecharge() {
  const raw = String(rechargeForm.amount).trim()
  const n = Number(raw)
  if (!raw || !Number.isFinite(n) || n <= 0) return ElMessage.warning('请输入正确的充值金额')
  if (n < 1) return ElMessage.warning('单笔充值金额不能低于 1 元')
  if (raw.includes('.') && raw.split('.')[1].length > 2) return ElMessage.warning('充值金额最多保留两位小数')
  if (n > 20000) return ElMessage.warning('单笔充值金额不能超过 20000 元')
  recharging.value = true
  try {
    const res = await api.post('/members/me/recharge', { amount: n, payMethod: rechargeForm.payMethod })
    member.value = res
    ElMessage.success(rechargeGift.value > 0
      ? `充值成功！到账 ￥${rechargeTotal.value}（含赠送 ￥${rechargeGift.value}）`
      : `充值成功！到账 ￥${rechargeAmount.value}`)
    rechargeVisible.value = false
    await loadMember()
  } finally {
    recharging.value = false
  }
}

// ---- 自助寄存茶叶 ----
const teaCategories = ['绿茶', '红茶', '乌龙茶', '白茶', '黑茶', '黄茶', '花茶', '普洱']
const storeTeaVisible = ref(false), storingTea = ref(false)
const storeTeaForm = reactive({ teaName: '', category: '', totalGrams: '', storageDate: '', shelfPreset: 180, shelfCustom: '', remark: '' })
function todayStr() {
  const d = new Date(); const p = n => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`
}
function openStoreTea() {
  Object.assign(storeTeaForm, { teaName: '', category: '', totalGrams: '', storageDate: todayStr(), shelfPreset: 180, shelfCustom: '', remark: '' })
  storeTeaVisible.value = true
}
async function doStoreTea() {
  if (!storeTeaForm.teaName.trim()) return ElMessage.warning('请填写茶叶名称')
  if (!storeTeaForm.category) return ElMessage.warning('请选择或填写茶叶品类')
  const grams = Number(storeTeaForm.totalGrams)
  if (!Number.isFinite(grams) || grams <= 0) return ElMessage.warning('请输入正确的重量（克）')
  const shelf = storeTeaForm.shelfPreset === 0 ? Number(storeTeaForm.shelfCustom) : storeTeaForm.shelfPreset
  if (!Number.isFinite(shelf) || shelf <= 0) return ElMessage.warning('请输入正确的保质期天数')
  storingTea.value = true
  try {
    const res = await api.post('/tea', {
      teaName: storeTeaForm.teaName.trim(), category: storeTeaForm.category,
      totalGrams: grams, storageDate: storeTeaForm.storageDate, shelfLifeDays: shelf, remark: storeTeaForm.remark
    })
    ElMessage.success(`寄存成功！罐号 ${res.canNo}，到期日期 ${res.expireDate}`)
    storeTeaVisible.value = false
    tab.value = 'tea'
    await loadTea()
  } finally {
    storingTea.value = false
  }
}

function applyRouteQuery(q) {
  if (q && q.tab && ['book', 'orders', 'tea', 'teaMenu'].includes(String(q.tab))) switchTab(String(q.tab))
  if (q && String(q.recharge) === '1') openRecharge()
}

const isFutureTime = s => !!s && new Date(String(s).replace(' ', 'T')).getTime() > Date.now()

function logout() { localStorage.clear(); router.push('/login') }
function goService() { router.push({ path: '/customer/messages', query: { service: 1 } }) }

onMounted(() => {
  loadAll(); loadRooms(); loadCoupons(); loadTea(); loadPackages(); loadRecommendations(); loadStoreStatus()
  applyRouteQuery(route.query)
  // 计时以秒为单位跳动；预估费用每 5 秒向后端刷新一次（仅订单页可见时）
  tickTimer = setInterval(() => { nowTick.value = Date.now() }, 1000)
  estTimer = setInterval(() => {
    if (tab.value === 'orders' && !document.hidden && mySessions.value.length) loadSessionEstimates()
  }, 5000)
})
watch(() => route.query, q => { applyRouteQuery(q) })
onBeforeUnmount(() => {
  if (tickTimer) clearInterval(tickTimer)
  if (estTimer) clearInterval(estTimer)
})
</script>

<style scoped>
.cust-app { min-height: 100vh; background: linear-gradient(180deg, #0f423d 0, #0f423d 180px, #eef4f3 180px, #eef4f3 100%); padding-bottom: 36px; }
.cust-header { max-width: 980px; margin: 0 auto; padding: 14px 16px 4px; }
.cust-header-inner { display: flex; align-items: center; justify-content: space-between; color: #fff; }
.cust-brand { display: flex; align-items: center; gap: 8px; font-size: 17px; font-weight: 700; letter-spacing: 1px; }
.logo-mark { width: 30px; height: 30px; border-radius: 9px; background: rgba(255, 255, 255, .16); display: inline-flex; align-items: center; justify-content: center; font-size: 15px; }
.cust-head-actions { display: flex; align-items: center; gap: 4px; }
.head-link { background: rgba(255, 255, 255, .12); color: #fff; border: 1px solid rgba(255, 255, 255, .35); border-radius: 16px; padding: 4px 12px; font-size: 12px; cursor: pointer; }
.head-link.head-service { background: rgba(255, 255, 255, .22); border-color: rgba(255, 255, 255, .6); font-weight: 600; }

.cust-main { max-width: 980px; margin: 0 auto; padding: 12px 16px 0; }
.store-rest-banner { background: #fff6ef; border: 1px solid #f3dccb; color: #a44a2a; border-radius: 12px; padding: 10px 14px; margin-bottom: 12px; font-size: 13px; line-height: 1.6; }
.store-rest-banner b { color: #c0392b; }

.wallet-card { background: linear-gradient(135deg, #ffffff 0%, #f2faf8 100%); border-radius: 18px; padding: 18px 20px 14px; box-shadow: 0 10px 28px rgba(8, 50, 46, .16); border: 1px solid rgba(255, 255, 255, .8); margin-bottom: 14px; }
.wallet-top { display: flex; justify-content: space-between; align-items: flex-start; gap: 10px; flex-wrap: wrap; }
.hello-name { font-size: 18px; font-weight: 700; color: #123f3a; }
.hello-sub { font-size: 12px; color: #6b7a77; margin-top: 4px; }
.wallet-btns { display: flex; gap: 6px; flex-wrap: wrap; }
.wallet-balances { display: flex; gap: 12px; margin-top: 14px; }
.bal-item { flex: 1; background: #f1f9f7; border: 1px solid #dcece9; border-radius: 12px; padding: 10px 12px; }
.bal-item span { display: block; font-size: 12px; color: #6b7a77; }
.bal-item b { display: block; font-size: 22px; color: #14524c; margin-top: 3px; letter-spacing: .3px; }
.bal-item.gift { background: #fdf7ec; border-color: #f1e2c6; }
.bal-item.gift b { color: #b27a19; }
.wallet-expire { font-size: 11.5px; color: #9a8b70; margin-top: 8px; }
.wallet-credit { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; font-size: 11.5px; margin-top: 6px; }

.cust-nav { display: grid; grid-template-columns: repeat(4, 1fr); background: #fff; border-radius: 14px; padding: 5px; box-shadow: 0 3px 14px rgba(20, 82, 76, .08); margin-bottom: 14px; position: sticky; top: 8px; z-index: 10; border: 1px solid #e6f0ee; }
.cust-nav button { position: relative; border: 0; background: transparent; padding: 9px 4px; border-radius: 10px; font-size: 13.5px; color: #5b6b68; cursor: pointer; display: flex; align-items: center; justify-content: center; gap: 5px; font-weight: 600; }
.cust-nav button.active { background: #14524c; color: #fff; box-shadow: 0 4px 12px rgba(20, 82, 76, .25); }
.nav-ico { width: 19px; height: 19px; border-radius: 50%; background: rgba(20, 82, 76, .1); display: inline-flex; align-items: center; justify-content: center; font-size: 11px; }
.cust-nav button.active .nav-ico { background: rgba(255, 255, 255, .2); }
.nav-dot { position: absolute; top: 3px; right: calc(50% - 46px); min-width: 16px; height: 16px; padding: 0 4px; border-radius: 8px; background: #d9534f; color: #fff; font-size: 10px; line-height: 16px; text-align: center; }

.tab-panel { animation: fadeIn .2s ease; }
@keyframes fadeIn { from { opacity: .4; transform: translateY(4px); } to { opacity: 1; transform: none; } }

.st-tip { margin: -4px 0 10px; font-size: 12px; line-height: 1.6; }
.st-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10px; }
.st-card { border: 1px solid #d9e9e5; border-radius: 12px; padding: 12px; background: #fff; display: flex; flex-direction: column; }
.st-card.soldout { background: #f7f9f9; opacity: .78; }
.st-top { display: flex; justify-content: space-between; align-items: flex-start; gap: 8px; }
.st-name b { font-size: 15.5px; color: #14524c; }
.st-cat { margin-left: 6px; font-size: 11px; color: #7a8885; }
.st-tag { flex: none; font-size: 10.5px; padding: 1px 7px; border-radius: 9px; font-weight: 700; white-space: nowrap; }
.st-tag.ENOUGH { background: #e7f6ef; color: #1f8a5c; }
.st-tag.LOW { background: #fff2df; color: #b26a12; }
.st-tag.SOLD_OUT { background: #f6e6e6; color: #b24646; }
.st-desc { margin-top: 6px; font-size: 12px; color: #61726f; line-height: 1.6; min-height: 28px; flex: 1; }
.st-stockline { display: flex; justify-content: space-between; align-items: baseline; margin-top: 6px; font-size: 12.5px; color: #3f5350; }
.st-stockline b { font-size: 15px; color: #14524c; }
.st-bar { height: 5px; border-radius: 4px; background: #edf3f2; margin: 6px 0 8px; overflow: hidden; }
.st-bar span { display: block; height: 100%; border-radius: 4px; background: #3ba58e; }
.st-bar span.LOW { background: #e2a23f; }
.st-bar span.SOLD_OUT { background: #d98f8f; }
.st-foot { display: flex; justify-content: space-between; align-items: center; gap: 8px; padding-top: 8px; border-top: 1px dashed #e2eeeb; }
.st-price { font-size: 15px; font-weight: 800; color: #1c6058; }
.st-price i { font-style: normal; font-size: 11px; font-weight: 400; color: #7a8885; margin-left: 2px; }
.to-card { border: 1px solid #dcebe7; border-radius: 12px; padding: 11px 12px; margin-bottom: 10px; background: #fbfdfd; }
.to-head { display: flex; justify-content: space-between; align-items: center; gap: 8px; }
.to-head b { color: #14524c; }
.to-meta { display: flex; justify-content: space-between; gap: 8px; flex-wrap: wrap; margin-top: 6px; font-size: 12.5px; color: #3f5350; }
.to-foot { display: flex; justify-content: space-between; align-items: center; gap: 8px; margin-top: 8px; padding-top: 7px; border-top: 1px dashed #e2eeeb; }
.to-foot .muted { font-size: 11.5px; }
.tea-order-dialog .book-line { display: flex; justify-content: space-between; align-items: center; gap: 10px; margin-bottom: 10px; font-size: 13px; }
.tea-order-total { margin-top: 12px; padding: 10px 12px; border-radius: 10px; background: #f2faf8; border: 1px solid #d6ebe6; font-size: 13px; }
.tea-order-total b { font-size: 18px; color: #14524c; margin: 0 2px; }
.tea-order-note { margin: 8px 0 0; font-size: 12px; line-height: 1.6; }
@media (max-width: 768px) {
  .st-grid { grid-template-columns: 1fr; }
}
.rec-card { background: linear-gradient(180deg, #f7fcfa, #ffffff); }
.rec-badge { display: inline-block; margin-left: 4px; padding: 1px 7px; border-radius: 9px; background: #e2f4ef; color: #14655b; font-size: 11px; font-weight: 700; vertical-align: middle; }
.rec-desc { margin: 0 0 8px; font-size: 12.5px; color: #4e625e; line-height: 1.7; }
.rec-ctx { display: inline-block; margin-left: 6px; padding: 1px 8px; border-radius: 9px; background: #fff3e2; color: #a86a17; font-size: 11.5px; font-weight: 600; }
.rec-attn { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; margin-bottom: 10px; }
.attn-label { font-size: 11.5px; color: #7a8885; }
.attn-chip { font-size: 11.5px; padding: 2px 8px; border-radius: 9px; background: #edf7f5; border: 1px solid #d3eae5; color: #14524c; font-weight: 600; }
.attn-note { font-size: 11px; color: #94a39f; }
.rec-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10px; }
.rec-item { border: 1px solid #d5e9e4; border-radius: 12px; padding: 12px 12px 10px; background: #fff; cursor: pointer; transition: all .18s ease; display: flex; flex-direction: column; min-width: 0; }
.rec-item:hover { border-color: #2f7a71; box-shadow: 0 6px 18px rgba(20, 82, 76, .12); transform: translateY(-2px); }
.rec-top { display: flex; align-items: flex-start; justify-content: space-between; gap: 8px; }
.rec-name { display: flex; align-items: baseline; gap: 6px; flex-wrap: wrap; min-width: 0; }
.rec-name b { font-size: 16px; color: #14524c; }
.rec-type { font-size: 11.5px; color: #7a8885; }
.rec-match { flex: none; font-size: 15px; font-weight: 800; color: #1f8a76; white-space: nowrap; }
.rec-match i { font-style: normal; font-size: 10.5px; font-weight: 500; color: #8aa19c; margin-right: 2px; }
.rec-reason { margin-top: 7px; font-size: 12.5px; color: #3f5350; line-height: 1.6; flex: 1; }
.rec-tags { display: flex; flex-wrap: wrap; gap: 4px; margin-top: 8px; }
.rec-tag { font-size: 10.5px; padding: 1px 7px; border-radius: 8px; background: #f0f8f6; color: #2f7a71; border: 1px solid #dcefeb; }
.rec-foot { display: flex; justify-content: space-between; align-items: center; gap: 8px; margin-top: 10px; padding-top: 8px; border-top: 1px dashed #e2eeeb; font-size: 12px; }
.rec-foot .muted { font-size: 11.5px; }
.rec-go { color: #14524c; font-weight: 700; white-space: nowrap; }
.rec-note { margin: 10px 0 0; font-size: 11.5px; line-height: 1.6; }
@media (max-width: 768px) {
  .rec-grid { grid-template-columns: 1fr; }
}
.tip-card { background: #f8fcfb; }
.tip-title { font-size: 13px; font-weight: 700; color: #14524c; margin-bottom: 6px; }
.tips { margin: 0; padding-left: 18px; color: #5f6f6c; font-size: 12.5px; line-height: 1.9; }

.session-card { border: 1px solid #cfe6e1; background: linear-gradient(180deg, #f7fcfa, #ffffff); border-radius: 14px; padding: 14px 14px 12px; margin-bottom: 12px; }
.session-card.over { border-color: #efc7c7; background: #fff7f6; }
.session-top { display: flex; justify-content: space-between; align-items: center; gap: 8px; margin-bottom: 10px; flex-wrap: wrap; }
.room-name { font-size: 16px; color: #14524c; margin-right: 6px; }
.session-remain { font-size: 14px; font-weight: 700; color: #1f7a68; }
.session-remain.over { color: #c74a4a; }
.session-meta { font-size: 12px; color: #7a8885; margin-top: 8px; line-height: 1.6; }
.session-actions { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 10px; }
.session-actions .el-button + .el-button { margin-left: 0; }

.order-card { border: 1px solid #e2eeeb; border-radius: 14px; padding: 12px 14px; margin-bottom: 10px; background: #fcfefd; }
.order-card:last-child { margin-bottom: 0; }
.order-head { display: flex; justify-content: space-between; align-items: center; gap: 8px; flex-wrap: wrap; }
.order-time { font-size: 12.5px; color: #5d6d69; margin-left: 4px; }
.order-body { display: flex; align-items: center; gap: 12px; flex-wrap: wrap; margin-top: 8px; }
.order-amount { font-size: 16px; font-weight: 700; color: #14524c; }
.order-code { font-size: 12.5px; color: #5d6d69; background: #f1f8f6; border-radius: 8px; padding: 3px 8px; }
.order-code b { color: #b27a19; letter-spacing: 1px; font-size: 14px; }
.order-actions { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 10px; padding-top: 10px; border-top: 1px dashed #e2eeeb; }
.order-actions .el-button + .el-button { margin-left: 0; }

.bill-row { display: flex; justify-content: space-between; align-items: center; gap: 8px; padding: 10px 2px; border-bottom: 1px dashed #e6efed; flex-wrap: wrap; }
.bill-row:last-child { border-bottom: 0; }
.bill-title { font-size: 13.5px; font-weight: 700; color: #1f3c37; }

.tea-item { border: 1px solid #e2eeeb; border-radius: 14px; padding: 12px 14px; margin-bottom: 10px; background: #fbfdfd; }
.tea-head { display: flex; justify-content: space-between; align-items: center; gap: 8px; }
.tea-head b { font-size: 15px; color: #14524c; }
.tea-cat { font-size: 12px; color: #6b7a77; margin-left: 6px; }
.tea-amount { margin-top: 8px; font-size: 13px; color: #3c4a47; }
.tea-amount b { font-size: 20px; color: #14524c; }
.tea-actions { margin-top: 8px; }

.empty-box { text-align: center; padding: 28px 10px; color: #7a8885; }
.empty-box p { margin: 0 0 12px; font-size: 13px; }
.empty-box.small { padding: 16px 10px; }
.empty-box.small p { margin: 0; }

.book-dialog { display: flex; flex-direction: column; gap: 12px; }
.book-line { display: flex; justify-content: space-between; align-items: center; gap: 10px; font-size: 13.5px; background: #f6fbfa; border: 1px solid #e3efed; border-radius: 10px; padding: 9px 12px; flex-wrap: wrap; }
.book-line b { color: #14524c; }
.pkg-row { display: flex; justify-content: space-between; align-items: center; gap: 8px; flex-wrap: wrap; }
.plan-tip { font-size: 12px; }
.plan-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px; }
.plan-card { display: flex; flex-direction: column; align-items: flex-start; gap: 4px; text-align: left; font: inherit; cursor: pointer;
  border: 1.5px solid #dfe9e7; border-radius: 12px; padding: 11px 12px; background: #fff; color: inherit; transition: border-color .15s, box-shadow .15s, background .15s; }
.plan-card:hover { border-color: #8fc2b8; }
.plan-card.active { border-color: #14524c; background: #f2faf8; box-shadow: 0 0 0 2px rgba(20, 82, 76, .12); }
.plan-head { display: flex; align-items: center; gap: 6px; width: 100%; flex-wrap: wrap; }
.plan-name { font-size: 13px; font-weight: 700; color: #21433f; }
.plan-price { font-size: 24px; font-weight: 800; color: #14524c; line-height: 1.15; }
.plan-price i { font-style: normal; font-size: 14px; font-weight: 700; margin-right: 1px; }
.plan-sub { font-size: 11.5px; color: #6b7d79; line-height: 1.45; }
.plan-note { font-size: 12px; }
.quote-foot { text-align: right; font-size: 13px; color: #5f6f6c; border-top: 1px dashed #d8e7e4; margin-top: 6px; padding-top: 6px; }
.quote-foot b { color: #14524c; font-size: 18px; }
@media (max-width: 420px) { .plan-grid { grid-template-columns: 1fr; } }
.quote-box { border: 1px dashed #cfe2de; border-radius: 12px; padding: 10px 12px; background: #fbfefd; }
.quote-total { font-size: 14px; margin-bottom: 4px; }
.quote-total b { color: #14524c; font-size: 20px; }
.quote-seg { display: flex; justify-content: space-between; font-size: 12.5px; color: #5f6f6c; padding: 3px 0; }
.field-block { display: flex; flex-direction: column; gap: 5px; }
.field-block > label { font-size: 12px; color: #6b7a77; font-weight: 600; }
.pay-group { display: flex; gap: 8px; flex-wrap: wrap; }
.pay-group .el-radio { margin-right: 0; }

.coupon-card { display: flex; gap: 12px; border: 1px solid #e4d3b0; border-radius: 12px; padding: 12px; margin-bottom: 10px; background: #fffbf3; }
.coupon-card.disabled { opacity: .58; filter: grayscale(.4); }
.coupon-left { width: 96px; flex: none; background: #f7e7c6; border-radius: 10px; display: flex; flex-direction: column; align-items: center; justify-content: center; padding: 8px 4px; color: #8a5a0d; }
.coupon-face { font-size: 19px; font-weight: 800; }
.coupon-cond { font-size: 11px; margin-top: 2px; }
.coupon-right { flex: 1; min-width: 0; }

@media (max-width: 640px) {
  .cust-app { background: linear-gradient(180deg, #0f423d 0, #0f423d 165px, #eef4f3 165px, #eef4f3 100%); }
  .cust-header { padding: 12px 14px 2px; }
  .cust-main { padding: 10px 12px 0; }
  .wallet-card { padding: 14px 14px 12px; border-radius: 16px; }
  .hello-name { font-size: 17px; }
  .bal-item b { font-size: 19px; }
  .cust-nav { top: 6px; margin-bottom: 12px; }
  .cust-nav button { font-size: 12.5px; padding: 8px 2px; }
  .nav-dot { right: calc(50% - 42px); }
  .session-actions .el-button, .order-actions .el-button { flex: 1 1 auto; }
}
.title-btns { display: inline-flex; gap: 6px; flex-wrap: wrap; }
.title-btns .el-button + .el-button, .wallet-btns .el-button + .el-button { margin-left: 0; }
.recharge-btn { font-weight: 700; }
.recharge-top { display: flex; justify-content: space-between; gap: 10px; flex-wrap: wrap; background: #f4faf9; border: 1px solid #e0eeeb; border-radius: 10px; padding: 9px 12px; font-size: 12.5px; color: #5f6f6c; margin-bottom: 12px; }
.recharge-top b { color: #14524c; font-size: 14px; }
.pkg-grid { display: grid; grid-template-columns: repeat(4, 1fr); gap: 8px; }
.pkg-card { position: relative; border: 1.5px solid #dcebe8; background: #fbfdfd; border-radius: 12px; padding: 16px 4px 10px; cursor: pointer; display: flex; flex-direction: column; align-items: center; gap: 4px; transition: all .15s; font-family: inherit; }
.pkg-card:hover { border-color: #2f7a71; }
.pkg-card.active { border-color: #14524c; background: #eaf5f3; box-shadow: 0 4px 12px rgba(20, 82, 76, .14); }
.pkg-tag { position: absolute; top: -9px; left: 50%; transform: translateX(-50%); background: #d98b2b; color: #fff; font-size: 10px; padding: 1px 7px; border-radius: 8px; white-space: nowrap; }
.pkg-amount { font-size: 18px; font-weight: 800; color: #14524c; }
.pkg-gift { font-size: 11.5px; color: #b07d2b; }
.recharge-sum { display: flex; justify-content: space-between; gap: 10px; flex-wrap: wrap; margin-top: 12px; background: #f6fbfa; border: 1px dashed #cfe2de; border-radius: 10px; padding: 9px 12px; font-size: 13px; color: #4a5f5b; }
.recharge-sum b { color: #14524c; font-size: 16px; }
.tea-form { display: flex; flex-direction: column; gap: 11px; }
.hint-box { font-size: 12px; color: #6b7a77; background: #f4faf9; border: 1px solid #e0eeeb; border-radius: 9px; padding: 8px 10px; line-height: 1.6; }
@media (max-width: 480px) {
  .pkg-grid { grid-template-columns: repeat(2, 1fr); }
  .wallet-btns { width: 100%; }
  .wallet-btns .el-button { flex: 1 1 auto; }
}

/* ---------- 核心：计时收费 ---------- */
.brand-badge { margin-left: 6px; padding: 1px 8px; font-size: 11px; font-weight: 600; color: #14524c; background: #f7e6c4; border-radius: 10px; letter-spacing: .5px; }
.billing-hero { position: relative; overflow: hidden; margin-bottom: 12px; padding: 16px 18px 14px; border-radius: 16px; color: #fff;
  background: linear-gradient(135deg, #0f423d 0%, #14524c 52%, #2a7a6f 100%); box-shadow: 0 10px 24px rgba(8, 50, 46, .22); }
.billing-hero::after { content: ""; position: absolute; right: -40px; top: -50px; width: 170px; height: 170px; border-radius: 50%; background: radial-gradient(circle, rgba(247, 230, 196, .28), rgba(247, 230, 196, 0)); pointer-events: none; }
.bh-head { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; margin-bottom: 12px; }
.bh-badge { flex: none; padding: 3px 10px; border-radius: 20px; font-size: 11.5px; font-weight: 700; letter-spacing: .5px; color: #5b3c0a; background: #f7e6c4; }
.bh-title { font-size: 17px; font-weight: 800; letter-spacing: .5px; }
.bh-steps { display: grid; grid-template-columns: repeat(4, 1fr); gap: 8px; }
.bh-step { display: flex; align-items: flex-start; gap: 7px; background: rgba(255, 255, 255, .09); border: 1px solid rgba(255, 255, 255, .16); border-radius: 10px; padding: 8px 9px; }
.bh-step i { flex: none; width: 18px; height: 18px; border-radius: 50%; background: #f7e6c4; color: #5b3c0a; font-style: normal; font-size: 11px; font-weight: 800; display: inline-flex; align-items: center; justify-content: center; margin-top: 1px; }
.bh-step b { display: block; font-size: 12.5px; font-weight: 700; margin-bottom: 2px; }
.bh-step span { display: block; font-size: 11px; line-height: 1.5; color: rgba(255, 255, 255, .78); }

.live-card { border-top: 3px solid #d98b2b; }
.live-bill { display: grid; grid-template-columns: 1fr 1.25fr; gap: 10px; margin: 10px 0 8px; }
.lb-cell { background: #f6fbfa; border: 1px solid #dcece9; border-radius: 12px; padding: 9px 12px; min-width: 0; }
.lb-cell.fee { background: #fdf8ef; border-color: #f0e2c8; }
.lb-cell span { display: block; font-size: 11.5px; color: #6b7a77; margin-bottom: 3px; }
.lb-time { display: block; font-size: 24px; font-weight: 800; letter-spacing: 1px; color: #14524c; font-variant-numeric: tabular-nums; line-height: 1.2; }
.lb-fee { display: block; font-size: 24px; font-weight: 800; color: #b06412; font-variant-numeric: tabular-nums; line-height: 1.2; }
.lb-cell em { display: block; margin-top: 3px; font-style: normal; font-size: 11px; color: #9a6a25; line-height: 1.5; }
.seg-line { display: flex; flex-wrap: wrap; align-items: center; gap: 4px 0; margin: 0 0 10px; padding: 7px 10px; background: #f8fbfb; border: 1px dashed #d9e8e5; border-radius: 9px; font-size: 11.5px; color: #5f6f6c; line-height: 1.7; }
.seg-label { flex: none; margin-right: 8px; font-weight: 700; color: #14524c; }
.seg-line .seg-chip { margin: 0 8px 0 0; color: #4a5f5b; }
.seg-total { margin-left: auto; color: #7a8885; }
.est-box { margin: 4px 0 10px; padding: 10px 12px; border-radius: 12px; background: #fdf8ef; border: 1px solid #f0e2c8; }
.est-main { display: flex; justify-content: space-between; align-items: baseline; gap: 8px; }
.est-main span { font-size: 12.5px; color: #7a6a4f; }
.est-main b { font-size: 22px; font-weight: 800; color: #b06412; font-variant-numeric: tabular-nums; }
.est-sub { margin-top: 4px; font-size: 11.5px; color: #8a7a5f; line-height: 1.6; }
.est-segs { margin: 6px 0 2px; display: flex; flex-wrap: wrap; }
.est-segs .seg-chip { margin: 0 6px 4px 0; padding: 1px 7px; background: #fff; border: 1px solid #efe0c6; border-radius: 8px; color: #7a6a4f; font-size: 11px; }

@media (max-width: 720px) {
  .bh-steps { grid-template-columns: repeat(2, 1fr); }
  .live-bill { grid-template-columns: 1fr; }
}
</style>
