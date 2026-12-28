<template>
  <div>
    <div class="topbar">
      <div class="brand">茶 · 共享茶室</div>
      <div class="user">
        <NotificationBell />
        <span>{{ member?.nickname || userName }}</span>
        <span class="link" @click="logout">退出</span>
      </div>
    </div>

    <div class="mobile-wrap">
      <!-- 会员卡片 -->
      <div class="card" v-if="member">
        <div class="flex" style="justify-content:space-between">
          <div>
            <div class="muted">{{ member.phone }} · 会员等级 {{ member.memberLevel }} · {{ (Number(member.discountRate) * 10).toFixed(1) }} 折</div>
            <div style="margin-top:6px">
              <span class="muted">储值余额</span>
              <span class="balance">￥{{ Number(member.principalBalance).toFixed(2) }}</span>
              <span class="muted" style="margin-left:10px">赠送</span>
              <span class="balance gift">￥{{ Number(member.giftBalance).toFixed(2) }}</span>
            </div>
            <div class="muted mt8" v-if="member.giftExpireAt">赠送金额有效期至 {{ member.giftExpireAt }}</div>
          </div>
          <span>
            <el-button size="small" @click="openMyTxns">余额流水</el-button>
            <el-button size="small" @click="openMyCoupons">优惠券</el-button>
          </span>
        </div>
      </div>

      <el-tabs v-model="tab" @tab-change="onTabChange">
        <!-- 订厢 -->
        <el-tab-pane label="预订包厢" name="book">
          <div class="card">
            <div class="card-title">选择到店时间</div>
            <el-date-picker v-model="range" type="datetimerange" value-format="YYYY-MM-DD HH:mm:ss"
              start-placeholder="开始时间" end-placeholder="结束时间" :default-time="defaultTimes" style="width:100%" />
            <div class="flex mt12">
              <el-button type="primary" style="background:#14524c" @click="searchRooms">查询可订包厢</el-button>
              <span class="muted">时间以 30 分钟为单位；当天可订时段按实时占用计算。</span>
            </div>
          </div>

          <div class="card" v-if="searched">
            <div class="card-title">可订包厢（{{ availRooms.length }}）</div>
            <div v-if="!availRooms.length" class="muted">该时段暂无空闲包厢，请换个时间试试。</div>
            <div class="room-grid">
              <div v-for="r in availRooms" :key="r.id" class="room-card">
                <div class="name">{{ r.roomName }}</div>
                <div class="meta">{{ r.roomType }} · 可坐 {{ r.capacity }} 人<br />{{ r.equipment || '' }}</div>
                <div class="mt8"><el-button size="small" type="primary" style="background:#14524c" @click="openBook(r)">预订这间</el-button></div>
              </div>
            </div>
          </div>
        </el-tab-pane>

        <!-- 我的订单 -->
        <el-tab-pane label="我的订单" name="orders">
          <div class="card" v-if="mySessions.length">
            <div class="card-title">正在使用</div>
            <div v-for="s in mySessions" :key="s.id" class="tea-card">
              <div class="flex" style="justify-content:space-between">
                <b>{{ s.roomName }} · {{ sessionLabel(s.status) }}</b>
                <el-tag size="small" :type="s.status === 5 ? 'danger' : s.status === 2 ? 'warning' : 'success'">{{ sessionLabel(s.status) }}</el-tag>
              </div>
              <div class="muted mt8">核销时间：{{ s.checkinTime }}　预计释放：{{ s.expectedReleaseTime }}</div>
              <div class="flex mt8">
                <el-button v-if="s.status === 1" size="small" plain @click="toggleLeave(s, 'leave')">临时离场</el-button>
                <el-button v-if="s.status === 2" size="small" type="success" plain @click="toggleLeave(s, 'return')">返回</el-button>
                <el-button size="small" @click="doExtend(s, 30)">续 30 分钟</el-button>
                <el-button size="small" @click="doExtend(s, 60)">续 60 分钟</el-button>
                <el-button size="small" type="warning" @click="openCheckout(s)">退厢结账</el-button>
              </div>
            </div>
          </div>

          <div class="card">
            <div class="card-title">我的订厢单 <el-button size="small" @click="loadAll">刷新</el-button></div>
            <el-table :data="myBookings" size="small" border empty-text="还没有订厢记录">
              <el-table-column label="包厢" prop="roomName" width="76" />
              <el-table-column label="时段" min-width="160">
                <template #default="{ row }">{{ row.startTime.slice(5, 16) }} ~ {{ row.endTime.slice(11, 16) }}</template>
              </el-table-column>
              <el-table-column label="金额" width="72" align="right">
                <template #default="{ row }">{{ row.totalAmount }}</template>
              </el-table-column>
              <el-table-column label="状态" width="82">
                <template #default="{ row }"><el-tag size="small" :type="bookingTag(row.status)">{{ bookingStatus(row.status) }}</el-tag></template>
              </el-table-column>
              <el-table-column label="操作" min-width="220">
                <template #default="{ row }">
                  <template v-if="row.status === 0">
                    <el-button size="small" type="primary" @click="pay(row, 'WALLET')">余额支付</el-button>
                    <el-button size="small" @click="pay(row, 'ONLINE')">在线支付</el-button>
                  </template>
                  <el-button v-if="row.status === 1" size="small" type="success" @click="checkin(row)">扫码核销(模拟)</el-button>
                  <el-button v-if="row.status === 0 || row.status === 1" size="small" @click="openReschedule(row)">改约</el-button>
                  <el-button v-if="row.status === 0 || row.status === 1" size="small" danger plain @click="cancel(row)">取消</el-button>
                  <span v-if="row.status >= 2 && row.status <= 4" class="muted">
                    {{ row.status === 2 ? '入场码 ' + row.entryCode : row.status === 4 && row.refundAmount > 0 ? '已退 ￥' + row.refundAmount : '—' }}
                  </span>
                </template>
              </el-table-column>
            </el-table>
          </div>

          <div class="card">
            <div class="card-title">我的账单</div>
            <el-table :data="myBills" size="small" border empty-text="暂无账单">
              <el-table-column label="账单号" prop="billNo" width="160" />
              <el-table-column label="包厢" prop="roomName" width="76" />
              <el-table-column label="原价" prop="originalAmount" width="70" align="right" />
              <el-table-column label="实付" prop="paidAmount" width="76" align="right" />
              <el-table-column label="操作" width="86">
                <template #default="{ row }"><el-button size="small" link type="primary" @click="openBill(row)">查看明细</el-button></template>
              </el-table-column>
            </el-table>
          </div>
        </el-tab-pane>

        <!-- 我的存茶 -->
        <el-tab-pane label="我的存茶" name="tea">
          <div class="card">
            <div class="card-title">存茶记录 <el-button size="small" @click="loadTea">刷新</el-button></div>
            <div v-if="!myTea.length" class="muted">还没有寄存茶叶，到店可让店员登记。</div>
            <div v-for="t in myTea" :key="t.id" class="tea-card">
              <div class="flex" style="justify-content:space-between">
                <b>{{ t.teaName }}（{{ t.category }}）</b>
                <el-tag size="small" v-if="t.status !== 1" type="info">{{ t.status === 3 ? '已取回' : '已报损' }}</el-tag>
                <el-tag size="small" v-else-if="t.daysLeft < 0" type="danger">已过期</el-tag>
                <el-tag size="small" v-else-if="t.nearExpire" type="warning">临期 {{ t.daysLeft }} 天</el-tag>
                <el-tag size="small" v-else type="success">在存</el-tag>
              </div>
              <div class="muted mt8">罐号 {{ t.canNo }} · 剩余 {{ t.remainingGrams }} 克 / 入库 {{ t.totalGrams }} 克<br />寄存日期 {{ t.storageDate }} · 到期日期 {{ t.expireDate }}</div>
              <div class="mt8"><el-button size="small" @click="openTeaUsages(t)">取用流水</el-button></div>
            </div>
          </div>
        </el-tab-pane>
      </el-tabs>
    </div>

    <!-- 预订弹窗 -->
    <el-dialog v-model="bookVisible" :title="'预订 · ' + (bookRoom?.roomName || '')" width="470px">
      <p class="muted">时段：{{ range?.[0] }} ~ {{ range?.[1] }}</p>
      <el-checkbox v-model="bookUsePkg" class="mt12">使用包段价（如有包段更划算）</el-checkbox>
      <div class="mt12" v-if="quote">
        <el-alert type="info" :closable="false">
          <div>原价 ￥{{ quote.originalAmount }}，会员折扣 -￥{{ quote.memberDiscount }}，<b>应付 ￥{{ quote.payableAmount }}</b></div>
          <div class="muted" v-for="(s, i) in quote.segments" :key="i">· {{ segType(s.segmentType) }}：{{ s.durationMinutes }} 分钟 ￥{{ s.amount }}</div>
        </el-alert>
      </div>
      <template #footer>
        <el-button @click="bookVisible = false">取消</el-button>
        <el-button @click="doQuote">试算</el-button>
        <el-button type="primary" style="background:#14524c" @click="createBooking">确认预订</el-button>
      </template>
    </el-dialog>

    <!-- 退厢结算 -->
    <el-dialog v-model="checkoutVisible" title="退厢结账" width="430px">
      <p class="muted">{{ checkoutSession?.roomName }} · 核销 {{ checkoutSession?.checkinTime }} · 预计释放 {{ checkoutSession?.expectedReleaseTime }}</p>
      <el-form label-width="90px" class="mt12">
        <el-form-item label="离场时间"><el-date-picker v-model="checkoutForm.endTime" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" style="width:100%" /></el-form-item>
        <el-form-item label="支付方式">
          <el-radio-group v-model="checkoutForm.payMethod">
            <el-radio value="WALLET">储值余额</el-radio>
            <el-radio value="ONLINE">在线支付（模拟）</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="优惠券">
          <el-select v-model="checkoutForm.couponId" clearable placeholder="不使用优惠券" style="width:100%">
            <el-option v-for="c in usableCoupons" :key="c.id" :label="couponLabel(c)" :value="c.id" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="checkoutVisible = false">取消</el-button>
        <el-button type="warning" @click="doCheckout">确认结账</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="txnVisible" title="我的储值流水" width="720px">
      <el-table :data="myTxns" size="small" border>
        <el-table-column label="时间" prop="createdAt" width="150" />
        <el-table-column label="类型" width="70">
          <template #default="{ row }">{{ ({ 1: '充值', 2: '赠送', 3: '消费', 4: '退款' }[row.txnType]) }}</template>
        </el-table-column>
        <el-table-column label="本金" prop="amount" width="80" align="right" />
        <el-table-column label="赠送" prop="giftAmount" width="80" align="right" />
        <el-table-column label="本金余额" prop="principalAfter" width="90" align="right" />
        <el-table-column label="赠送余额" prop="giftAfter" width="90" align="right" />
        <el-table-column label="备注" prop="remark" min-width="130" />
      </el-table>
    </el-dialog>

    <el-dialog v-model="usagesVisible" :title="'取用流水 · ' + (usageTarget?.teaName || '')" width="640px">
      <el-table :data="usageList" size="small" border>
        <el-table-column label="时间" prop="usedAt" width="150" />
        <el-table-column label="取用克数" prop="grams" width="90" align="right" />
        <el-table-column label="经办人" prop="operatorName" width="90" />
        <el-table-column label="备注" prop="remark" min-width="140" />
      </el-table>
    </el-dialog>

    <el-dialog v-model="couponVisible" title="我的优惠券" width="580px">
      <div v-if="!myCoupons.length" class="muted" style="text-align:center;padding:20px 0">暂无优惠券</div>
      <div v-for="c in myCoupons" :key="c.id" class="tea-card">
        <div class="flex" style="justify-content:space-between">
          <b>{{ c.couponName }}</b>
          <el-tag size="small" :type="c.status === 0 ? 'success' : 'info'">{{ c.status === 0 ? '可使用' : c.status === 1 ? '已使用' : '已过期' }}</el-tag>
        </div>
        <div class="muted mt8">{{ couponLabel(c) }}<br />有效期 {{ c.validFrom }} ~ {{ c.validTo }}</div>
      </div>
    </el-dialog>

    <el-dialog v-model="rescheduleVisible" title="改约" width="470px">
      <p class="muted">原时段：{{ rescheduleRow?.startTime }} ~ {{ rescheduleRow?.endTime }}</p>
      <el-form label-width="90px" class="mt12">
        <el-form-item label="改约包厢">
          <el-select v-model="rescheduleForm.roomId" style="width:100%">
            <el-option v-for="r in rooms" :key="r.id" :label="r.roomName + '（' + r.roomType + '）'" :value="r.id" :disabled="r.status === 3" />
          </el-select>
        </el-form-item>
        <el-form-item label="新时段">
          <el-date-picker v-model="rescheduleForm.range" type="datetimerange" value-format="YYYY-MM-DD HH:mm:ss" :default-time="defaultTimes" style="width:100%" />
        </el-form-item>
      </el-form>
      <p class="muted">改约后按新时段重新计价，多退少补；已核销订单不可改约。</p>
      <template #footer>
        <el-button @click="rescheduleVisible = false">取消</el-button>
        <el-button type="primary" style="background:#14524c" @click="doReschedule">确认改约</el-button>
      </template>
    </el-dialog>

    <BillDialog v-model="billVisible" :bill="currentBill" />
  </div>
</template>

<script setup>
import { reactive, ref, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import api from '../api'
import BillDialog from '../components/BillDialog.vue'
import NotificationBell from '../components/NotificationBell.vue'

const router = useRouter()
const userName = localStorage.getItem('tea_name') || ''
const tab = ref('book')
const member = ref(null)
const range = ref([])
const defaultTimes = [new Date(2000, 0, 1, 14, 0, 0), new Date(2000, 0, 1, 16, 0, 0)]
const nowStr = (offset = 0) => {
  const d = new Date(Date.now() + offset * 60000)
  const p = n => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:00`
}
const bookingStatus = s => ({ 0: '待支付', 1: '已支付', 2: '已核销', 3: '已完成', 4: '已取消', 5: '已爽约' }[s] || '—')
const bookingTag = s => ({ 0: 'warning', 1: 'primary', 2: 'success', 3: 'success', 4: 'info', 5: 'danger' }[s] || 'info')
const segType = t => ({ 1: '分时', 2: '包段', 3: '阶梯', 4: '起步补差', 5: '换厢结转' }[t] || t)
const sessionLabel = s => ({ 1: '使用中', 2: '临时离场', 3: '待结算', 4: '已结算', 5: '已超时' }[s] || '—')
const couponLabel = c => `${c.couponName}（${c.discountType === 2 ? (Number(c.faceValue) * 10).toFixed(1) + '折' : '减' + c.faceValue + '元'}，满${c.minAmount}可用）`
const isCouponUsable = c => {
  if (c.status !== 0) return false
  const now = new Date()
  return new Date(c.validFrom.replace(' ', 'T')) <= now && new Date(c.validTo.replace(' ', 'T')) >= now
}
const usableCoupons = computed(() => myCoupons.value.filter(isCouponUsable))

async function loadMember() {
  try { member.value = await api.get('/members/me') } catch (e) {}
}
async function loadAll() { await Promise.all([loadMember(), loadBookings(), loadSessions(), loadBills()]) }
async function loadBookings() { try { myBookings.value = await api.get('/bookings') } catch (e) {} }
async function loadSessions() { try { mySessions.value = await api.get('/sessions/active') } catch (e) {} }
async function loadBills() { try { myBills.value = await api.get('/bills') } catch (e) {} }
async function loadTea() { try { myTea.value = await api.get('/tea') } catch (e) {} }
async function loadRooms() { try { rooms.value = await api.get('/rooms') } catch (e) {} }
async function loadCoupons() { try { myCoupons.value = await api.get('/coupons/me') } catch (e) {} }
function onTabChange(name) {
  if (name === 'orders') { loadBookings(); loadSessions(); loadBills(); }
  if (name === 'tea') loadTea()
}
onMounted(() => { loadAll(); loadRooms(); loadCoupons(); range.value = [nextHalfHour(), addHours(nextHalfHour(), 2)]; loadTea() })
function nextHalfHour() {
  const d = new Date(Date.now() + 30 * 60000)
  d.setMinutes(d.getMinutes() >= 30 ? 30 : 0, 0, 0)
  const p = n => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:00`
}
function addHours(s, h) {
  const d = new Date(s.replace(' ', 'T'))
  d.setHours(d.getHours() + h)
  const p = n => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:00`
}

const myBookings = ref([]), mySessions = ref([]), myBills = ref([]), myTea = ref([]), rooms = ref([]), myCoupons = ref([])
const searched = ref(false), availRooms = ref([])
async function searchRooms() {
  if (!range.value || range.value.length !== 2) return ElMessage.warning('请选择起止时间')
  availRooms.value = await api.get('/bookings/available', { params: { start: range.value[0], end: range.value[1] } })
  searched.value = true
}
const bookVisible = ref(false), bookRoom = ref(null), bookUsePkg = ref(false), quote = ref(null)
function openBook(room) { bookRoom.value = room; bookUsePkg.value = false; quote.value = null; bookVisible.value = true }
async function doQuote() {
  quote.value = await api.post('/bookings/quote', {
    roomId: bookRoom.value.id, startTime: range.value[0], endTime: range.value[1], usePackage: bookUsePkg.value
  })
}
async function createBooking() {
  const res = await api.post('/bookings', {
    roomId: bookRoom.value.id, startTime: range.value[0], endTime: range.value[1], usePackage: bookUsePkg.value
  })
  ElMessage.success(`预订成功：${res.bookingNo}，应付 ￥${res.totalAmount}，入场码 ${res.entryCode}`)
  bookVisible.value = false
  tab.value = 'orders'
  await loadAll()
}
async function pay(row, payMethod) {
  await api.post(`/bookings/${row.id}/pay`, { payMethod })
  ElMessage.success('支付成功'); await loadAll()
}
async function cancel(row) {
  await ElMessageBox.confirm('确认取消该订厢？将按距离开场时间执行退改规则。', '取消订厢', { type: 'warning' })
  const res = await api.post(`/bookings/${row.id}/cancel`, { reason: '顾客取消' })
  ElMessage.success(`已取消，退款 ￥${res.refundAmount}`); await loadAll()
}
async function checkin(row) {
  await ElMessageBox.confirm('模拟到店扫码核销，核销后立即开始计时。', '到店核销', { type: 'info' })
  await api.post('/sessions/checkin', { bookingId: row.id, checkinTime: nowStr() })
  ElMessage.success('核销成功，已开始计时'); await loadAll()
}
async function doExtend(s, minutes) {
  await api.post(`/sessions/${s.id}/extend`, { minutes })
  ElMessage.success('续时成功'); await loadSessions()
}
async function toggleLeave(s, action) {
  await api.post(`/sessions/${s.id}/${action}`)
  ElMessage.success(action === 'leave' ? '已登记临时离场，计时继续' : '已返回，继续计时')
  await loadSessions()
}
// ---- 优惠券 ----
const couponVisible = ref(false)
async function openMyCoupons() { await loadCoupons(); couponVisible.value = true }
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
  await loadAll()
}
const checkoutVisible = ref(false), checkoutSession = ref(null)
const checkoutForm = reactive({ endTime: '', payMethod: 'WALLET', couponId: null })
async function openCheckout(s) {
  checkoutSession.value = s
  Object.assign(checkoutForm, { endTime: nowStr(), payMethod: 'WALLET', couponId: null })
  await loadCoupons()
  checkoutVisible.value = true
}
const billVisible = ref(false), currentBill = ref(null)
async function doCheckout() {
  const res = await api.post(`/sessions/${checkoutSession.value.id}/checkout`, {
    endTime: checkoutForm.endTime, payMethod: checkoutForm.payMethod, couponId: checkoutForm.couponId || null
  })
  ElMessage.success(`结账成功，实付 ￥${res.paidAmount}`)
  checkoutVisible.value = false
  currentBill.value = res; billVisible.value = true
  await loadAll()
}
async function openBill(row) { currentBill.value = await api.get(`/bills/${row.id}`); billVisible.value = true }

const txnVisible = ref(false), myTxns = ref([])
async function openMyTxns() { myTxns.value = await api.get('/members/me/transactions'); txnVisible.value = true }

const usagesVisible = ref(false), usageTarget = ref(null), usageList = ref([])
async function openTeaUsages(t) { usageTarget.value = t; usageList.value = await api.get(`/tea/${t.id}/usages`); usagesVisible.value = true }

function logout() { localStorage.clear(); router.push('/login') }
</script>

<style scoped>
.balance { font-size: 20px; font-weight: 700; color: #14524c; margin-left: 4px; }
.balance.gift { color: #b7791f; }
:deep(.el-tabs__item.is-active) { color: #14524c; }
:deep(.el-tabs__active-bar) { background-color: #14524c; }
</style>
