<template>
  <div>
    <div class="topbar">
      <div class="brand">茶 · 共享茶室运营台</div>
      <div class="user">
        <NotificationBell />
        <span>{{ roleName }}：{{ userName }}</span>
        <span class="link" @click="logout">退出登录</span>
      </div>
    </div>

    <div class="page-wrap">
      <el-tabs v-model="tab" @tab-change="onTabChange">
        <!-- ================= 运营台 ================= -->
        <el-tab-pane label="运营台" name="ops">
          <div class="card">
            <div class="card-title">包厢实时状态 <span class="muted">空闲可预订 · 在用计费中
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
            <div class="card-title">新建订厢</div>
            <div class="flex">
              <el-select v-model="bookForm.memberId" placeholder="选择会员" style="width:170px">
                <el-option v-for="m in members" :key="m.id" :label="m.nickname + '（' + m.phone + '）'" :value="m.id" />
              </el-select>
              <el-select v-model="bookForm.roomId" placeholder="选择包厢" style="width:150px">
                <el-option v-for="r in rooms" :key="r.id" :label="r.roomName + '（' + r.roomType + '）'" :value="r.id" :disabled="r.status === 3" />
              </el-select>
              <el-date-picker v-model="bookForm.range" type="datetimerange" value-format="YYYY-MM-DD HH:mm:ss"
                start-placeholder="开始时间" end-placeholder="结束时间" :default-time="defaultTimes" style="width:360px" />
              <el-checkbox v-model="bookForm.usePackage">使用包段价</el-checkbox>
              <el-button @click="doQuote">试算</el-button>
              <el-button type="primary" style="background:#14524c" @click="createBooking">创建订厢</el-button>
            </div>
            <div v-if="quoteInfo" class="mt8 muted">
              试算结果：使用 {{ quoteInfo.totalMinutes }} 分钟，原价 ￥{{ quoteInfo.originalAmount }}，会员折扣 -￥{{ quoteInfo.memberDiscount }}，
              <b style="color:#14524c">应付 ￥{{ quoteInfo.payableAmount }}</b>
              <span v-if="quoteInfo.packageUsed">（已使用包段价）</span>
              <span v-for="(s, i) in quoteInfo.segments" :key="i" style="margin-left:10px">
                [{{ segType(s.segmentType) }} {{ s.durationMinutes }}分 ￥{{ s.amount }}]
              </span>
            </div>
            <p class="muted mt8">提示：时间需选择 30 分钟的整数倍；输入框可手动输入，如 2026-12-29 19:00:00。新订厢需先支付后才能核销开台。</p>
          </div>

          <div class="card">
            <div class="card-title">订厢单 <el-button size="small" @click="loadBase">刷新</el-button></div>
            <el-table :data="bookings.slice(0, 20)" size="small" border>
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
                  <el-button v-if="row.status === 0 || row.status === 1" size="small" danger plain @click="cancelBooking(row)">取消</el-button>
                  <span v-if="row.status >= 2" class="muted">{{ row.status === 4 && row.refundAmount > 0 ? '已退 ￥' + row.refundAmount : '—' }}</span>
                </template>
              </el-table-column>
            </el-table>
          </div>

          <div class="card">
            <div class="card-title">在用计时 <span class="muted">续时、换厢、退厢结算</span></div>
            <el-table :data="sessions" size="small" border empty-text="暂无在用包厢">
              <el-table-column label="顾客" prop="memberName" width="90" />
              <el-table-column label="当前包厢" prop="roomName" width="90" />
              <el-table-column label="核销时间" prop="checkinTime" width="150" />
              <el-table-column label="预计释放" prop="expectedReleaseTime" width="150" />
              <el-table-column label="状态" width="86">
                <template #default="{ row }"><el-tag size="small" :type="row.status === 5 ? 'danger' : 'success'">{{ sessionStatus(row.status) }}</el-tag></template>
              </el-table-column>
              <el-table-column label="操作" min-width="250">
                <template #default="{ row }">
                  <el-button size="small" @click="openExtend(row)">续时</el-button>
                  <el-button size="small" @click="openChange(row)">换厢</el-button>
                  <el-button size="small" type="warning" @click="openCheckout(row)">退厢结算</el-button>
                </template>
              </el-table-column>
            </el-table>
          </div>

          <div class="card">
            <div class="card-title">最近账单 <el-button size="small" @click="loadBase">刷新</el-button></div>
            <el-table :data="bills.slice(0, 8)" size="small" border empty-text="暂无账单">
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
        </el-tab-pane>

        <!-- ================= 会员与储值 ================= -->
        <el-tab-pane label="会员与储值" name="members">
          <div class="card">
            <div class="card-title">会员档案</div>
            <el-table :data="members" size="small" border>
              <el-table-column label="姓名" prop="nickname" width="100" />
              <el-table-column label="手机号" prop="phone" width="130" />
              <el-table-column label="等级" prop="memberLevel" width="70" />
              <el-table-column label="折扣" width="80">
                <template #default="{ row }">{{ (Number(row.discountRate) * 10).toFixed(1) }} 折</template>
              </el-table-column>
              <el-table-column label="本金余额" prop="principalBalance" width="100" align="right" />
              <el-table-column label="赠送余额" prop="giftBalance" width="100" align="right" />
              <el-table-column label="赠送有效期" prop="giftExpireAt" width="160" />
              <el-table-column label="操作" min-width="170">
                <template #default="{ row }">
                  <el-button size="small" type="primary" @click="openRecharge(row)">充值</el-button>
                  <el-button size="small" @click="openMemberTxns(row)">流水</el-button>
                </template>
              </el-table-column>
            </el-table>
          </div>
        </el-tab-pane>

        <!-- ================= 存茶台账 ================= -->
        <el-tab-pane label="存茶台账" name="tea">
          <div class="card">
            <div class="card-title">
              存茶记录
              <span>
                <el-button size="small" type="primary" style="background:#14524c" @click="openTeaAdd">新增寄存</el-button>
              </span>
            </div>
            <el-alert v-if="teaReminders.length" type="warning" :closable="false" class="mb12"
              :title="'临期或已过期提醒：' + teaReminders.map(t => t.memberName + ' 的 ' + t.teaName + '（罐号 ' + t.canNo + '，' + (t.daysLeft < 0 ? '已过期 ' + Math.abs(t.daysLeft) + ' 天' : '还剩 ' + t.daysLeft + ' 天') + '）').join('；')" />
            <el-table :data="teaList" size="small" border>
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
              <el-table-column label="操作" min-width="170">
                <template #default="{ row }">
                  <el-button size="small" type="primary" :disabled="row.status !== 1 || Number(row.remainingGrams) <= 0" @click="openConsume(row)">取用</el-button>
                  <el-button size="small" @click="openTeaUsages(row)">流水</el-button>
                </template>
              </el-table-column>
            </el-table>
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
        </el-tab-pane>
      </el-tabs>
    </div>

    <!-- 核销弹窗 -->
    <el-dialog v-model="checkinVisible" title="核销开台" width="430px">
      <p class="muted">订厢单：{{ currentBooking?.bookingNo }} ｜ 顾客：{{ currentBooking?.memberName }} ｜ 包厢：{{ currentBooking?.roomName }}</p>
      <el-form label-width="90px" class="mt12">
        <el-form-item label="核销时间"><el-date-picker v-model="checkinTime" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" style="width:100%" /></el-form-item>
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
          <el-date-picker v-model="changeForm.switchTime" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" style="width:100%" />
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
        <el-form-item label="退厢时间"><el-date-picker v-model="checkoutForm.endTime" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" style="width:100%" /></el-form-item>
        <el-form-item label="支付方式">
          <el-radio-group v-model="checkoutForm.payMethod">
            <el-radio value="WALLET">储值账户（先扣赠送）</el-radio>
            <el-radio value="ONLINE">在线支付（模拟）</el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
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

    <BillDialog v-model="billVisible" :bill="currentBill" />
  </div>
</template>

<script setup>
import { reactive, ref, computed, nextTick, onBeforeUnmount } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import * as echarts from 'echarts'
import api from '../api'
import BillDialog from '../components/BillDialog.vue'
import NotificationBell from '../components/NotificationBell.vue'

const router = useRouter()
const userName = localStorage.getItem('tea_name') || ''
const role = localStorage.getItem('tea_role') || ''
const roleName = role === 'STORE_MANAGER' ? '店长' : '店员'
const canManage = role === 'STORE_MANAGER'

const tab = ref('ops')
const rooms = ref([]), members = ref([]), bookings = ref([]), sessions = ref([]), bills = ref([]), teaList = ref([])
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
  } catch (e) { /* handled */ }
}
loadBase()

function logout() { localStorage.clear(); router.push('/login') }
async function runNotifyTasks() {
  const r = await api.post('/notifications/run-tasks')
  ElMessage.success(`检查完成：开场提醒 ${r.startRemind} 条、释放提醒 ${r.releaseRemind} 条、超时 ${r.overtime} 条、存茶临期 ${r.teaExpire} 条`)
}
function onTabChange(name) {
  if (name === 'stats') nextTick(loadStats)
  else if (name === 'ops') loadBase()
}

const roomStatus = s => ({ 0: '空闲', 1: '订厢锁定', 2: '在用', 3: '维护中' }[s] || '—')
const roomTag = s => ({ 0: 'success', 1: 'warning', 2: 'warning', 3: 'danger' }[s] || 'info')
const bookingStatus = s => ({ 0: '待支付', 1: '已支付', 2: '已核销', 3: '已完成', 4: '已取消', 5: '已爽约' }[s] || '—')
const bookingTag = s => ({ 0: 'warning', 1: 'primary', 2: 'success', 3: 'success', 4: 'info', 5: 'danger' }[s] || 'info')
const sessionStatus = s => ({ 1: '使用中', 2: '临时离场', 3: '待结算', 4: '已结算', 5: '已超时' }[s] || '—')
const segType = t => ({ 1: '分时', 2: '包段', 3: '阶梯', 4: '起步补差', 5: '换厢结转' }[t] || t)
const sessionOfRoom = id => sessions.value.find(s => s.roomId === id)
const teaStatus = s => ({ 1: '在存', 2: '临期', 3: '已取回', 4: '已报损' }[s] || '—')
const txnTypeName = t => ({ 1: '充值', 2: '赠送', 3: '消费', 4: '退款' }[t] || t)
const dayTypeName = t => ({ 1: '工作日', 2: '周末', 3: '节假日' }[t] || t)
const teaReminders = computed(() => teaList.value.filter(t => t.nearExpire || (t.status === 1 && t.daysLeft < 0)))

// ---- 订厢 ----
const bookForm = reactive({ memberId: null, roomId: null, range: [], usePackage: false })
const quoteInfo = ref(null)
async function doQuote() {
  if (!bookForm.roomId || !bookForm.range || bookForm.range.length !== 2) return ElMessage.warning('请选择包厢与起止时间')
  quoteInfo.value = await api.post('/bookings/quote', {
    roomId: bookForm.roomId, memberId: bookForm.memberId,
    startTime: bookForm.range[0], endTime: bookForm.range[1], usePackage: bookForm.usePackage
  })
}
async function createBooking() {
  if (!bookForm.memberId || !bookForm.roomId || !bookForm.range || bookForm.range.length !== 2) return ElMessage.warning('请完整填写订厢信息')
  const res = await api.post('/bookings', {
    roomId: bookForm.roomId, memberId: bookForm.memberId,
    startTime: bookForm.range[0], endTime: bookForm.range[1], usePackage: bookForm.usePackage
  })
  ElMessage.success(`订厢成功：${res.bookingNo}，应付 ￥${res.totalAmount}，入场码 ${res.entryCode}`)
  quoteInfo.value = null; bookForm.range = []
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
const checkoutVisible = ref(false), checkoutSession = ref(null), checkoutForm = reactive({ endTime: '', payMethod: 'WALLET' })
const billVisible = ref(false), currentBill = ref(null)
function openCheckout(row) { checkoutSession.value = row; checkoutForm.endTime = nowStr(30); checkoutVisible.value = true }
async function doCheckout() {
  const res = await api.post(`/sessions/${checkoutSession.value.id}/checkout`, checkoutForm)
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
const usagesVisible = ref(false), usageTarget = ref(null), usageList = ref([])
async function openTeaUsages(row) {
  usageTarget.value = row; usageList.value = await api.get(`/tea/${row.id}/usages`); usagesVisible.value = true
}

// ---- 统计 ----
const statRange = ref([nowStr(-6 * 1440).slice(0, 10), nowStr().slice(0, 10)])
const stats = ref(null)
const chartDaily = ref(null), chartRoom = ref(null), chartHour = ref(null)
let chartInstances = []
async function loadStats() {
  stats.value = await api.get('/stats/overview', { params: { from: statRange.value?.[0], to: statRange.value?.[1] } })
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
onBeforeUnmount(() => { chartInstances.forEach(c => c && c.dispose()); chartInstances = [] })
</script>

<style scoped>
.sub-title { margin: 0 0 8px; font-size: 13px; color: #14524c; }
.mb12 { margin-bottom: 12px; }
:deep(.el-tabs__item.is-active) { color: #14524c; }
:deep(.el-tabs__active-bar) { background-color: #14524c; }
</style>
