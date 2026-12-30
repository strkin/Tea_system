<template>
  <div class="msg-page" :class="{ 'show-detail': !!detail }">
    <header class="msg-header">
      <div class="msg-header-inner">
        <button type="button" class="hd-btn" @click="goBack">‹ 返回</button>
        <div class="hd-title">消息中心</div>
        <div class="hd-actions">
          <button type="button" class="hd-btn" @click="changePwdVisible = true">改密</button>
          <button type="button" class="hd-btn" :disabled="totalUnread === 0" @click="readAll">全部已读</button>
        </div>
      </div>
    </header>

    <div class="msg-body">
      <!-- 会话列表 -->
      <aside class="conv-list">
        <div v-if="isStaff" class="list-tools">
          <button type="button" class="new-chat-btn" @click="openNewChat">＋ 发起会话</button>
          <span class="muted">{{ isServiceAgent ? '搜索并联系顾客或同事' : '搜索并联系客服 / 店员 / 店长' }}</span>
        </div>
        <div v-if="!loading && !convs.length" class="list-empty">
          <div class="empty-ico">{{ isCustomer ? '服' : '信' }}</div>
          <p>暂时没有消息</p>
          <span class="muted" v-if="isCustomer">有问题可以直接联系客服；订厢、支付、开场提醒等通知也会出现在这里</span>
          <span class="muted" v-else>{{ isServiceAgent ? '这里只显示与顾客、同事的会话；点击“＋ 发起会话”联系顾客或同事' : '同事消息与系统通知会出现在这里，可发起会话联系同事；顾客咨询仅客服可见' }}</span>
          <div class="empty-actions">
            <el-button v-if="isCustomer" type="primary" round @click="startServiceChat">联系客服</el-button>
            <el-button v-else-if="isStaff" type="primary" round @click="openNewChat">发起会话</el-button>
          </div>
        </div>
        <div v-for="c in convPager.rows" :key="c.key" class="conv-item"
             :class="{ active: activeKey === c.key, unread: c.unreadCount > 0 }" @click="openConv(c)">
          <div class="conv-avatar" :class="c.category">{{ catChar(c.category) }}</div>
          <div class="conv-main">
            <div class="conv-line">
              <span class="conv-title">{{ c.title }}</span>
              <span class="conv-time">{{ shortTime(c.lastTime) }}</span>
            </div>
            <div class="conv-line sub">
              <span class="conv-snippet">
                <span v-if="c.unreadCount > 0" class="unread-dot"></span>{{ snippet(c) }}
              </span>
              <span v-if="c.unreadCount > 0" class="unread-badge">{{ c.unreadCount }}</span>
            </div>
            <div class="conv-meta" v-if="c.subtitle">{{ c.subtitle }}</div>
          </div>
        </div>
        <div class="conv-pager" v-if="convPager.total > convPager.size">
          <AppPager v-model:page="convPager.page" v-model:size="convPager.size" :total="convPager.total" :page-sizes="[8, 16, 30]" align="center" :hide-on-single="false" />
        </div>
        <p class="list-foot muted">{{ isServiceAgent ? '仅显示与顾客、同事的会话；顾客咨询与同事消息会实时刷新，打开会话即已读。' : '顾客咨询与同事消息会实时刷新；系统每 60 秒自动检查开场提醒、释放提醒、超时占用、存茶临期与爽约订单；打开会话即已读。' }}</p>
      </aside>

      <!-- 会话详情 -->
      <section class="conv-detail" v-if="detail">
        <div class="detail-head">
          <button type="button" class="detail-back" @click="backToList">‹ 消息列表</button>
          <div class="detail-avatar" :class="detail.category">{{ catChar(detail.category) }}</div>
          <div class="detail-title">
            <b>{{ detail.title }}</b>
            <span class="muted" v-if="detail.subtitle">{{ detail.subtitle }}</span>
          </div>
        </div>

        <!-- 客服 / 同事对话 -->
        <template v-if="detail.source === 'chat'">
          <div class="thread chat-thread" ref="threadRef">
            <div v-if="!detail.messages.length" class="chat-empty">
              <div class="empty-ico chat-empty-ico">{{ peerChar() }}</div>
              <p v-if="isCustomer">您好，这里是门店客服。订厢、存茶、充值、退款等问题都可以直接告诉我们，客服会尽快回复。</p>
              <p v-else>还没有消息，发送第一条消息开始对话吧。</p>
            </div>
            <template v-for="(m, i) in detail.messages" :key="m.id">
              <div v-if="i === 0 || dayOf(m.createdAt) !== dayOf(detail.messages[i - 1].createdAt)" class="day-sep">
                {{ dayLabel(m.createdAt) }}
              </div>
              <div class="chat-row" :class="{ mine: m.mine }">
                <div class="chat-avatar" :class="detail.category">{{ m.mine ? '我' : peerChar() }}</div>
                <div class="chat-main">
                  <div class="chat-name">{{ senderLabel(m) }}</div>
                  <div class="chat-bubble">{{ m.content }}</div>
                  <div class="chat-time">
                    <span v-if="m.mine" class="read-tag" :class="{ 'is-read': m.read }">{{ m.read ? '已读' : '未读' }}</span>{{ m.createdAt.slice(5, 16) }}
                  </div>
                </div>
              </div>
            </template>
          </div>
          <div v-if="auditWarn" class="audit-warn">
            <span class="audit-ico">!</span>
            <span class="audit-text">{{ auditWarn }}</span>
            <button type="button" class="audit-close" @click="auditWarn = ''">关闭</button>
          </div>
          <div class="chat-input">
            <el-input v-model="draft" type="textarea" :autosize="{ minRows: 1, maxRows: 4 }" resize="none" maxlength="1000"
              :placeholder="chatPlaceholder" @keydown="onDraftKey" @input="auditWarn = ''" />
            <el-button type="primary" round :loading="sending" :disabled="!draft.trim()" @click="sendMessage">发送</el-button>
          </div>
        </template>

        <!-- 系统通知对话 -->
        <template v-else>
          <div class="thread" ref="threadRef">
            <template v-for="(m, i) in detail.messages" :key="m.id">
              <div v-if="i === 0 || dayOf(m.createdAt) !== dayOf(detail.messages[i - 1].createdAt)" class="day-sep">
                {{ dayLabel(m.createdAt) }}
              </div>
              <div class="bubble-row">
                <div class="bubble-avatar" :class="detail.category">{{ catChar(detail.category) }}</div>
                <div class="bubble">
                  <div class="b-title">{{ m.title }}</div>
                  <div class="b-content">{{ m.content }}</div>
                  <div class="b-time">{{ m.createdAt.slice(5, 16) }}</div>
                </div>
              </div>
            </template>
          </div>

          <div class="detail-actions" v-if="action">
            <el-button type="primary" round class="action-btn" @click="goAction">{{ action.label }}</el-button>
          </div>
        </template>
      </section>

      <section class="conv-detail empty" v-else>
        <div class="detail-empty">
          <div class="empty-ico">信</div>
          <p>点击左侧消息，查看完整对话详情</p>
          <el-button v-if="isCustomer" type="primary" round style="margin-top: 14px" @click="startServiceChat">联系客服</el-button>
        </div>
      </section>
    </div>

    <!-- 发起会话：所有员工可发起同事会话（客服↔店员↔店长），仅客服可联系顾客；支持按角色/姓名/手机号搜索 -->
    <el-dialog v-model="newChatVisible" title="发起会话" width="460px" align-center>
      <div class="new-chat-dialog">
        <el-radio-group v-model="newChat.type" class="new-chat-types" @change="onNewChatTypeChange">
          <el-radio-button v-if="isServiceAgent" value="SERVICE">联系顾客</el-radio-button>
          <el-radio-button value="INTERNAL">联系同事</el-radio-button>
        </el-radio-group>
        <el-input v-model="newChat.keyword" clearable
          :placeholder="newChat.type === 'SERVICE' ? '搜索顾客：输入姓名或手机号' : '搜索同事：输入角色（客服/店员/店长）、姓名或手机号'"
          @input="newChat.targetId = null" />
        <el-select v-if="newChat.type === 'SERVICE'" v-model="newChat.targetId" no-data-text="未找到匹配的顾客" placeholder="选择顾客" style="width:100%">
          <el-option v-for="m in filteredMembers" :key="m.id" :label="m.label" :value="m.id" />
        </el-select>
        <el-select v-else v-model="newChat.targetId" no-data-text="未找到匹配的同事" placeholder="选择同事" style="width:100%">
          <el-option v-for="s in filteredStaff" :key="s.id" :label="s.label" :value="s.id" />
        </el-select>
        <p class="muted search-count" v-if="newChat.type === 'SERVICE'">共 {{ filteredMembers.length }} 位顾客<span v-if="newChat.keyword">（搜索：{{ newChat.keyword }}）</span></p>
        <p class="muted search-count" v-else>共 {{ filteredStaff.length }} 位同事<span v-if="newChat.keyword">（搜索：{{ newChat.keyword }}）</span></p>
        <p class="muted" v-if="newChat.type === 'SERVICE'">将进入该顾客的客服会话，顾客会在消息中心看到你的消息。</p>
        <p class="muted" v-else>仅你和对方可以看到这段同事对话；可搜索角色名（如客服、店员、店长）。</p>
      </div>
      <template #footer>
        <el-button round @click="newChatVisible = false">取消</el-button>
        <el-button type="primary" round @click="confirmNewChat">开始对话</el-button>
      </template>
    </el-dialog>

    <ChangePasswordDialog v-model="changePwdVisible" />
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted, onBeforeUnmount, nextTick } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import api from '../api'
import AppPager from '../components/AppPager.vue'
import ChangePasswordDialog from '../components/ChangePasswordDialog.vue'
import { usePager } from '../utils/usePager'

const router = useRouter()
const route = useRoute()
const isCustomer = computed(() => route.meta.role === 'CUSTOMER')
const isStaff = computed(() => !isCustomer.value)
const myRole = localStorage.getItem('tea_role') || ''
const changePwdVisible = ref(false)
/** 是否客服角色：仅 CUSTOMER_SERVICE 可查看顾客客服会话、联系顾客 */
const isServiceAgent = computed(() => myRole === 'CUSTOMER_SERVICE')

const chats = ref([])
const notis = ref([])
const convs = computed(() => [
  ...chats.value.map(c => ({ ...c, key: 'chat-' + c.id, source: 'chat', category: c.type === 'INTERNAL' ? 'internal' : 'service' })),
  ...notis.value.map(c => ({ ...c, source: 'notify' }))
])
const convPager = usePager(convs, 8)
const detail = ref(null)
const activeKey = ref('')
const loading = ref(true)
const threadRef = ref(null)
const draft = ref('')
const sending = ref(false)
const auditWarn = ref('')
let detailTimer = null
let listTimer = null

const totalUnread = computed(() => convs.value.reduce((s, c) => s + (c.unreadCount || 0), 0))
const chatPlaceholder = computed(() => {
  if (isCustomer.value) return '输入消息，Enter 发送（Shift+Enter 换行）'
  return detail.value?.type === 'SERVICE' ? '回复顾客，Enter 发送' : '输入消息，Enter 发送'
})

const catChar = c => ({ booking: '订', tea: '茶', wallet: '钱', service: '服', internal: '员' }[c] || '信')
const snippet = c => c.source === 'chat' ? (c.lastContent || '暂无消息，点击开始对话') : `${c.lastTitle}：${c.lastContent}`
const dayOf = s => (s || '').slice(0, 10)
function todayStr() {
  const d = new Date(); const p = n => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`
}
function shortTime(s) {
  if (!s) return ''
  return dayOf(s) === todayStr() ? s.slice(11, 16) : s.slice(5, 16)
}
function dayLabel(s) {
  return dayOf(s) === todayStr() ? '今天' : s.slice(0, 10)
}

const action = computed(() => {
  const d = detail.value
  if (!d || d.source === 'chat') return null
  if (d.bizType === 'BOOKING') {
    return isCustomer.value
      ? { label: '查看我的订厢单', to: '/customer?tab=orders' }
      : { label: '前往运营台处理', to: '/admin?tab=ops' }
  }
  if (d.bizType === 'TEA') {
    return isCustomer.value
      ? { label: '查看我的存茶', to: '/customer?tab=tea' }
      : { label: '前往存茶台账', to: '/admin?tab=tea' }
  }
  if (d.bizType === 'WALLET') {
    return isCustomer.value ? { label: '去充值', to: '/customer?recharge=1' } : null
  }
  return null
})
function goAction() {
  if (action.value) router.push(action.value.to)
}

async function scrollBottom() {
  await nextTick()
  if (threadRef.value) threadRef.value.scrollTop = threadRef.value.scrollHeight
}
function isNearBottom() {
  const el = threadRef.value
  if (!el) return true
  return el.scrollHeight - el.scrollTop - el.clientHeight < 80
}

async function loadChats() {
  try { chats.value = await api.get('/chat/conversations') } catch (e) { chats.value = [] }
}
async function loadNotis() {
  // 客服的消息中心只保留与顾客/同事的会话，不加载系统运营通知
  if (isServiceAgent.value) { notis.value = []; return }
  try { notis.value = await api.get('/notifications/conversations') } catch (e) { notis.value = [] }
}

async function openConv(c) {
  auditWarn.value = ''
  activeKey.value = c.key
  if (c.source === 'chat') return openChat(c.id)
  try {
    const d = await api.get('/notifications/conversation', { params: { bizType: c.bizType, bizId: c.bizId } })
    d.source = 'notify'
    detail.value = d
    const n = notis.value.find(x => x.key === c.key)
    if (n) n.unreadCount = 0
    await scrollBottom()
  } catch (e) {
    detail.value = null
  }
}

async function openChat(id) {
  activeKey.value = 'chat-' + id
  try {
    const d = await api.get(`/chat/conversations/${id}`)
    d.source = 'chat'
    d.category = d.type === 'INTERNAL' ? 'internal' : 'service'
    detail.value = d
    const c = chats.value.find(x => x.id === id)
    if (c) c.unreadCount = 0
    await scrollBottom()
  } catch (e) {
    detail.value = null
  }
}

async function startServiceChat() {
  try {
    const d = await api.post('/chat/service')
    d.source = 'chat'
    d.category = 'service'
    await loadChats()
    const c = chats.value.find(x => x.id === d.id)
    if (c) c.unreadCount = 0
    detail.value = d
    activeKey.value = 'chat-' + d.id
    await scrollBottom()
  } catch (e) {}
}

async function sendMessage() {
  const text = draft.value.trim()
  if (!text || sending.value || detail.value?.source !== 'chat') return
  sending.value = true
  auditWarn.value = ''
  try {
    const m = await api.post(`/chat/conversations/${detail.value.id}/messages`, { content: text })
    detail.value.messages.push(m)
    draft.value = ''
    const c = chats.value.find(x => x.id === detail.value.id)
    if (c) {
      c.lastContent = m.content.length > 120 ? m.content.slice(0, 120) + '…' : m.content
      c.lastTime = m.createdAt
      c.unreadCount = 0
    }
    await scrollBottom()
  } catch (e) {
    if (e && (e.code === 422 || e.moderated)) {
      const msg = e.message || '消息包含不当内容，已被拦截'
      auditWarn.value = msg
      ElMessageBox.alert(msg, '消息审核警告', { type: 'warning', confirmButtonText: '我知道了' }).catch(() => {})
    }
  } finally { sending.value = false }
}
function onDraftKey(e) {
  if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) {
    e.preventDefault()
    sendMessage()
  }
}

function senderLabel(m) {
  if (m.mine) return '我'
  const suffix = m.senderPhone ? `（${m.senderPhone}）` : ''
  if (detail.value?.type === 'SERVICE' && isCustomer.value) {
    const base = m.senderName ? '客服 · ' + m.senderName : '客服'
    return base + suffix
  }
  const base = m.senderName || '对方'
  // 员工端查看时，客服发出的消息同样在姓名后显示联系电话
  if (m.senderType === 'STAFF' && m.senderRole === 'CUSTOMER_SERVICE') return base + suffix
  return base
}
function peerChar() {
  const d = detail.value
  if (!d) return '服'
  if (d.type === 'INTERNAL') return '员'
  return isCustomer.value ? '服' : '客'
}

function backToList() {
  auditWarn.value = ''
  detail.value = null
  activeKey.value = ''
  loadAll()
}
async function readAll() {
  try {
    await Promise.all([api.post('/notifications/read-all'), api.post('/chat/read-all')])
  } catch (e) {}
  chats.value.forEach(c => { c.unreadCount = 0 })
  notis.value.forEach(c => { c.unreadCount = 0 })
  if (detail.value && detail.value.messages) detail.value.messages.forEach(m => { m.readFlag = 1 })
}
function goBack() {
  router.push(isCustomer.value ? '/customer' : '/admin')
}

async function loadAll() {
  await Promise.all([loadChats(), loadNotis()])
  loading.value = false
}

// ---- 客服发起会话（仅客服角色可用，支持按姓名/手机号/类别搜索） ----
const newChatVisible = ref(false)
const newChat = reactive({ type: 'SERVICE', targetId: null, keyword: '' })
const contacts = reactive({ members: [], staff: [] })
const matchKw = (kw, fields) => fields.some(v => String(v || '').toLowerCase().includes(kw))
const filteredMembers = computed(() => {
  const kw = newChat.keyword.trim().toLowerCase()
  if (!kw) return contacts.members
  return contacts.members.filter(m => matchKw(kw, [m.nickname, m.phone, m.label]))
})
const filteredStaff = computed(() => {
  const kw = newChat.keyword.trim().toLowerCase()
  if (!kw) return contacts.staff
  return contacts.staff.filter(s => matchKw(kw, [s.name, s.phone, s.roleName, s.label]))
})
function onNewChatTypeChange() {
  newChat.targetId = null
  newChat.keyword = ''
}
async function openNewChat() {
  if (!isStaff.value) return
  newChat.type = isServiceAgent.value ? 'SERVICE' : 'INTERNAL'
  newChat.targetId = null
  newChat.keyword = ''
  try {
    const c = await api.get('/chat/contacts')
    contacts.members = c.members || []
    contacts.staff = c.staff || []
    newChatVisible.value = true
  } catch (e) {}
}
async function confirmNewChat() {
  if (!newChat.targetId) return ElMessage.warning(newChat.type === 'SERVICE' ? '请选择顾客' : '请选择同事')
  const body = newChat.type === 'SERVICE'
    ? { type: 'SERVICE', memberId: newChat.targetId }
    : { type: 'INTERNAL', staffId: newChat.targetId }
  const d = await api.post('/chat/conversations', body)
  newChatVisible.value = false
  d.source = 'chat'
  d.category = d.type === 'INTERNAL' ? 'internal' : 'service'
  await loadChats()
  const c = chats.value.find(x => x.id === d.id)
  if (c) c.unreadCount = 0
  detail.value = d
  activeKey.value = 'chat-' + d.id
  await scrollBottom()
}

// ---- 轮询：4 秒刷新当前对话，5 秒刷新会话列表 ----
async function pollDetail() {
  const d = detail.value
  if (!d || d.source !== 'chat') return
  try {
    const nd = await api.get(`/chat/conversations/${d.id}`, { silent: true })
    if (detail.value !== d) return
    const oldLast = d.messages?.length ? d.messages[d.messages.length - 1].id : 0
    const newLast = nd.messages?.length ? nd.messages[nd.messages.length - 1].id : 0
    const readSig = ms => (ms || []).map(m => (m.mine ? (m.read ? '1' : '0') : '_')).join('')
    if (newLast !== oldLast || (nd.messages?.length || 0) !== (d.messages?.length || 0) || readSig(nd.messages) !== readSig(d.messages)) {
      const stick = isNearBottom()
      nd.source = 'chat'
      nd.category = d.category
      detail.value = nd
      const c = chats.value.find(x => x.id === d.id)
      if (c && nd.messages?.length) {
        const last = nd.messages[nd.messages.length - 1]
        c.lastContent = last.content.length > 120 ? last.content.slice(0, 120) + '…' : last.content
        c.lastTime = last.createdAt
      }
      if (stick || nd.messages?.[nd.messages.length - 1]?.mine) await scrollBottom()
    }
  } catch (e) {}
}
async function pollChats() {
  try {
    const list = await api.get('/chat/conversations', { silent: true })
    if (detail.value?.source === 'chat') {
      const a = list.find(x => x.id === detail.value.id)
      if (a) a.unreadCount = 0
    }
    chats.value = list
  } catch (e) {}
}

onMounted(async () => {
  detailTimer = setInterval(pollDetail, 4000)
  listTimer = setInterval(pollChats, 5000)
  await loadAll()
  if (isCustomer.value && route.query.service) {
    await startServiceChat()
    return
  }
  if (window.innerWidth > 860 && convs.value.length && !detail.value) openConv(convs.value[0])
})
onBeforeUnmount(() => {
  if (detailTimer) clearInterval(detailTimer)
  if (listTimer) clearInterval(listTimer)
})
</script>

<style scoped>
.msg-page { min-height: 100vh; display: flex; flex-direction: column; background: #eef4f3; }
.msg-header { background: linear-gradient(90deg, #0d3a36 0%, #14524c 60%, #1f6a62 100%); color: #fff; position: sticky; top: 0; z-index: 20; box-shadow: 0 2px 12px rgba(13, 58, 54, .18); }
.msg-header-inner { max-width: 1080px; margin: 0 auto; height: 54px; padding: 0 14px; display: flex; align-items: center; justify-content: space-between; gap: 10px; }
.hd-btn { background: rgba(255, 255, 255, .14); color: #fff; border: 1px solid rgba(255, 255, 255, .38); border-radius: 16px; padding: 5px 12px; font-size: 12.5px; cursor: pointer; white-space: nowrap; }
.hd-btn:disabled { opacity: .45; cursor: default; }
.hd-actions { display: flex; align-items: center; gap: 6px; }
.hd-title { font-size: 16px; font-weight: 700; letter-spacing: 1px; }
.msg-body { flex: 1; width: 100%; max-width: 1080px; margin: 0 auto; padding: 12px; display: flex; gap: 12px; align-items: stretch; height: calc(100vh - 54px); }

.conv-list { flex: 0 0 340px; min-width: 0; background: #fff; border: 1px solid #e3efed; border-radius: 14px; box-shadow: 0 2px 12px rgba(20, 82, 76, .06); display: flex; flex-direction: column; overflow-y: auto; min-height: 0; }
.list-tools { flex: none; display: flex; align-items: center; justify-content: space-between; gap: 8px; padding: 10px 12px; border-bottom: 1px solid #eef5f3; background: #f8fcfb; position: sticky; top: 0; z-index: 1; }
.new-chat-btn { background: #14524c; color: #fff; border: none; border-radius: 14px; padding: 6px 12px; font-size: 12.5px; font-weight: 600; cursor: pointer; }
.new-chat-btn:hover { background: #1b6a62; }
.list-tools .muted { font-size: 11.5px; }
.conv-item { display: flex; gap: 10px; padding: 12px 14px; cursor: pointer; border-bottom: 1px solid #f0f6f5; transition: background .15s; }
.conv-item:hover { background: #f5fbfa; }
.conv-item.active { background: #eaf4f2; }
.conv-avatar, .bubble-avatar, .detail-avatar, .chat-avatar { flex: none; display: flex; align-items: center; justify-content: center; font-weight: 700; color: #fff; background: #4e8d84; }
.conv-avatar { width: 38px; height: 38px; border-radius: 11px; font-size: 15px; }
.conv-avatar.tea, .bubble-avatar.tea, .detail-avatar.tea, .chat-avatar.tea { background: #b07d2b; }
.conv-avatar.wallet, .bubble-avatar.wallet, .detail-avatar.wallet, .chat-avatar.wallet { background: #3d7fb5; }
.conv-avatar.system, .bubble-avatar.system, .detail-avatar.system, .chat-avatar.system { background: #6c7a87; }
.conv-avatar.service, .detail-avatar.service, .chat-avatar.service { background: #14524c; }
.conv-avatar.internal, .detail-avatar.internal, .chat-avatar.internal { background: #6b5ca5; }
.conv-main { flex: 1; min-width: 0; }
.conv-line { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.conv-title { font-size: 14px; font-weight: 600; color: #1d3a36; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.conv-item.unread .conv-title { font-weight: 800; color: #14524c; }
.conv-time { flex: none; font-size: 11.5px; color: #93a19e; }
.conv-line.sub { margin-top: 4px; }
.conv-snippet { font-size: 12.5px; color: #75847f; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; flex: 1; min-width: 0; }
.unread-dot { display: inline-block; width: 7px; height: 7px; border-radius: 50%; background: #d9534f; margin-right: 5px; vertical-align: 1px; }
.unread-badge { flex: none; min-width: 18px; height: 18px; padding: 0 5px; border-radius: 9px; background: #d9534f; color: #fff; font-size: 11px; line-height: 18px; text-align: center; }
.conv-meta { margin-top: 4px; font-size: 11.5px; color: #9aa8a5; }
.list-foot { margin: auto 0 0; padding: 10px 14px; line-height: 1.6; border-top: 1px dashed #e2eeeb; flex: none; }
.conv-pager { flex: none; padding: 0 10px 8px; }
.conv-pager :deep(.app-pager) { margin-top: 4px; }

.conv-detail { flex: 1; min-width: 0; background: #fff; border: 1px solid #e3efed; border-radius: 14px; box-shadow: 0 2px 12px rgba(20, 82, 76, .06); display: flex; flex-direction: column; min-height: 0; overflow: hidden; }
.detail-head { display: flex; align-items: center; gap: 10px; padding: 12px 16px; border-bottom: 1px solid #e8f2f0; background: #f8fcfb; flex: none; }
.detail-avatar { width: 36px; height: 36px; border-radius: 10px; font-size: 14px; }
.detail-back { display: none; background: #eef7f5; color: #14524c; border: 1px solid #d9eae7; border-radius: 14px; padding: 5px 10px; font-size: 12.5px; cursor: pointer; flex: none; }
.detail-title { display: flex; flex-direction: column; gap: 2px; min-width: 0; }
.detail-title b { font-size: 15px; color: #123f3a; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.thread { flex: 1; overflow-y: auto; padding: 14px 16px 8px; background: linear-gradient(180deg, #f4faf9 0%, #fbfdfd 100%); }
.day-sep { text-align: center; font-size: 11.5px; color: #93a19e; margin: 6px 0 12px; }
.bubble-row { display: flex; gap: 9px; margin-bottom: 14px; align-items: flex-start; }
.bubble-avatar { width: 32px; height: 32px; border-radius: 10px; font-size: 13px; }
.bubble { max-width: 82%; background: #fff; border: 1px solid #e2eeec; border-radius: 4px 14px 14px 14px; padding: 10px 13px 8px; box-shadow: 0 2px 8px rgba(20, 82, 76, .05); }
.b-title { font-size: 13px; font-weight: 700; color: #14524c; margin-bottom: 4px; }
.b-content { font-size: 13.5px; color: #2f3f3c; line-height: 1.8; white-space: pre-wrap; word-break: break-word; }
.b-time { font-size: 11px; color: #9aa8a5; margin-top: 5px; text-align: right; }
.detail-actions { flex: none; padding: 10px 16px 14px; border-top: 1px solid #edf4f3; background: #fff; display: flex; justify-content: center; }
.action-btn { min-width: 210px; }

/* ---- 客服 / 同事对话气泡 ---- */
.chat-thread { display: flex; flex-direction: column; }
.chat-empty { margin: auto; text-align: center; color: #7a8885; font-size: 13px; padding: 36px 20px; line-height: 1.8; }
.chat-empty p { margin: 0 auto; max-width: 360px; }
.chat-empty-ico { margin-bottom: 10px; }
.chat-row { display: flex; gap: 9px; margin-bottom: 14px; align-items: flex-start; }
.chat-row.mine { flex-direction: row-reverse; }
.chat-avatar { width: 32px; height: 32px; border-radius: 10px; font-size: 13px; }
.chat-main { display: flex; flex-direction: column; align-items: flex-start; min-width: 0; max-width: 76%; }
.chat-row.mine .chat-main { align-items: flex-end; }
.chat-name { font-size: 11.5px; color: #84938f; margin: 0 4px 3px; }
.chat-bubble { background: #fff; border: 1px solid #e2eeec; border-radius: 4px 14px 14px 14px; padding: 9px 12px; font-size: 13.5px; line-height: 1.7; color: #2f3f3c; white-space: pre-wrap; word-break: break-word; box-shadow: 0 2px 8px rgba(20, 82, 76, .05); }
.chat-row.mine .chat-bubble { background: #14524c; border-color: #14524c; color: #fff; border-radius: 14px 4px 14px 14px; box-shadow: 0 2px 10px rgba(20, 82, 76, .22); }
.chat-time { font-size: 11px; color: #9aa8a5; margin: 4px 4px 0; }
.read-tag { font-size: 11px; font-weight: 600; margin-right: 5px; color: #c98a2e; }
.read-tag.is-read { color: #2f9a86; }
.audit-warn { flex: none; display: flex; align-items: center; gap: 8px; padding: 8px 14px; background: #fff6e6; border-top: 1px solid #f0dcb8; color: #9a5b0c; font-size: 12.5px; line-height: 1.5; }
.audit-ico { flex: none; width: 18px; height: 18px; border-radius: 50%; background: #d98a22; color: #fff; font-weight: 800; font-size: 12px; display: inline-flex; align-items: center; justify-content: center; }
.audit-text { flex: 1; min-width: 0; }
.audit-close { flex: none; border: 0; background: transparent; color: #9a5b0c; font-size: 12px; cursor: pointer; text-decoration: underline; padding: 0 2px; }
.chat-input { flex: none; display: flex; align-items: flex-end; gap: 8px; padding: 10px 14px 12px; border-top: 1px solid #edf4f3; background: #fff; }
.chat-input .el-textarea { flex: 1; }
.chat-input .el-textarea__inner { border-radius: 12px; font-size: 13.5px; line-height: 1.6; padding: 8px 12px; }
.chat-input .el-button { flex: none; height: 36px; }
.new-chat-dialog { display: flex; flex-direction: column; gap: 12px; }
.new-chat-dialog .muted { font-size: 12px; line-height: 1.6; margin: 0; }
.new-chat-dialog .search-count { margin-top: -6px; color: #14857a; }

.conv-detail.empty { align-items: center; justify-content: center; }
.detail-empty { text-align: center; color: #8b9a96; font-size: 13px; padding: 60px 10px; }
.empty-ico { width: 46px; height: 46px; border-radius: 50%; background: #e8f3f1; color: #14524c; font-weight: 700; font-size: 17px; display: flex; align-items: center; justify-content: center; margin: 0 auto 10px; }
.list-empty { text-align: center; padding: 40px 18px; }
.list-empty p { margin: 0 0 6px; font-size: 13.5px; color: #5f6f6c; }
.empty-actions { margin-top: 12px; display: flex; justify-content: center; }

@media (max-width: 860px) {
  .msg-body { padding: 8px; gap: 8px; height: calc(100vh - 54px); }
  .conv-list, .conv-detail { flex: 1 1 100%; width: 100%; border-radius: 12px; }
  .msg-page.show-detail .conv-list { display: none; }
  .msg-page:not(.show-detail) .conv-detail { display: none; }
  .detail-back { display: inline-flex; align-items: center; }
  .detail-avatar { display: none; }
  .bubble { max-width: 86%; }
  .chat-main { max-width: 80%; }
  .chat-input { padding: 8px 10px 10px; }
  .audit-warn { padding: 7px 10px; font-size: 12px; }
}
</style>
