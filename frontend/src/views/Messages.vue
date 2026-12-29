<template>
  <div class="msg-page" :class="{ 'show-detail': !!detail }">
    <header class="msg-header">
      <div class="msg-header-inner">
        <button type="button" class="hd-btn" @click="goBack">‹ 返回</button>
        <div class="hd-title">消息中心</div>
        <button type="button" class="hd-btn" :disabled="totalUnread === 0" @click="readAll">全部已读</button>
      </div>
    </header>

    <div class="msg-body">
      <!-- 会话列表 -->
      <aside class="conv-list">
        <div v-if="isStaff" class="list-tools">
          <button type="button" class="new-chat-btn" @click="openNewChat">＋ 发起会话</button>
          <span class="muted">联系顾客或店员</span>
        </div>
        <div v-if="!loading && !convs.length" class="list-empty">
          <div class="empty-ico">{{ isCustomer ? '服' : '信' }}</div>
          <p>暂时没有消息</p>
          <span class="muted" v-if="isCustomer">有问题可以直接联系客服；订厢、支付、开场提醒等通知也会出现在这里</span>
          <span class="muted" v-else>顾客咨询与同事消息会出现在这里，也可以主动发起会话</span>
          <div class="empty-actions">
            <el-button v-if="isCustomer" type="primary" round @click="startServiceChat">联系客服</el-button>
            <el-button v-else type="primary" round @click="openNewChat">发起会话</el-button>
          </div>
        </div>
        <div v-for="c in convs" :key="c.key" class="conv-item"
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
        <p class="list-foot muted">顾客咨询与同事消息会实时刷新；系统每 60 秒自动检查开场提醒、释放提醒、超时占用、存茶临期与爽约订单；打开会话即已读。</p>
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
          <button v-if="detail.source === 'chat'" type="button" class="call-btn" :disabled="!!call || !!incoming" @click="startCall">语音通话</button>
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
                  <div class="chat-time">{{ m.createdAt.slice(5, 16) }}</div>
                </div>
              </div>
            </template>
          </div>
          <div v-if="call" class="call-bar" :class="callPhase">
            <div class="call-info">
              <span class="call-dot"></span>
              <div>
                <div class="call-peer">{{ call.peerName || '语音通话' }} · {{ callStatusText }}</div>
                <div class="call-sub">{{ callPhase === 'connected' ? '已接通 · 浏览器点对点语音' : (call.isCaller ? '等待对方接听…' : '正在建立语音连接…') }}</div>
              </div>
            </div>
            <el-button type="danger" round size="small" @click="hangupCall">{{ callPhase === 'calling' ? '取消呼叫' : '挂断' }}</el-button>
          </div>
          <div class="chat-input">
            <el-input v-model="draft" type="textarea" :autosize="{ minRows: 1, maxRows: 4 }" resize="none" maxlength="1000"
              :placeholder="chatPlaceholder" @keydown="onDraftKey" />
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

    <!-- 员工发起会话 -->
    <el-dialog v-model="newChatVisible" title="发起会话" width="440px" align-center>
      <div class="new-chat-dialog">
        <el-radio-group v-model="newChat.type" class="new-chat-types" @change="newChat.targetId = null">
          <el-radio-button value="SERVICE">联系顾客</el-radio-button>
          <el-radio-button value="INTERNAL">联系店员</el-radio-button>
        </el-radio-group>
        <el-select v-if="newChat.type === 'SERVICE'" v-model="newChat.targetId" filterable placeholder="选择顾客" style="width:100%">
          <el-option v-for="m in contacts.members" :key="m.id" :label="m.label" :value="m.id" />
        </el-select>
        <el-select v-else v-model="newChat.targetId" filterable placeholder="选择店员" style="width:100%">
          <el-option v-for="s in contacts.staff" :key="s.id" :label="s.label" :value="s.id" />
        </el-select>
        <p class="muted" v-if="newChat.type === 'SERVICE'">将进入该顾客的客服会话，顾客会在消息中心看到你的消息。</p>
        <p class="muted" v-else>仅你和对方可以看到这段同事对话。</p>
      </div>
      <template #footer>
        <el-button round @click="newChatVisible = false">取消</el-button>
        <el-button type="primary" round @click="confirmNewChat">开始对话</el-button>
      </template>
    </el-dialog>

    <!-- 语音来电 -->
    <div v-if="incoming" class="incoming-mask">
      <div class="incoming-card">
        <div class="incoming-avatar">话</div>
        <div class="incoming-title">{{ incoming.peerName || incoming.callerName }} 邀请你语音通话</div>
        <div class="incoming-sub">45 秒内无人接听会自动取消</div>
        <div class="incoming-actions">
          <el-button round @click="rejectIncoming">拒绝</el-button>
          <el-button type="primary" round @click="acceptIncoming">接听</el-button>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted, onBeforeUnmount, nextTick } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import api from '../api'

const router = useRouter()
const route = useRoute()
const isCustomer = computed(() => route.meta.role === 'CUSTOMER')
const isStaff = computed(() => !isCustomer.value)

const chats = ref([])
const notis = ref([])
const convs = computed(() => [
  ...chats.value.map(c => ({ ...c, key: 'chat-' + c.id, source: 'chat', category: c.type === 'INTERNAL' ? 'internal' : 'service' })),
  ...notis.value.map(c => ({ ...c, source: 'notify' }))
])
const detail = ref(null)
const activeKey = ref('')
const loading = ref(true)
const threadRef = ref(null)
const draft = ref('')
const sending = ref(false)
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
  try { notis.value = await api.get('/notifications/conversations') } catch (e) { notis.value = [] }
}

async function openConv(c) {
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
  if (detail.value?.type === 'SERVICE' && isCustomer.value) {
    const base = m.senderName ? '客服 · ' + m.senderName : '客服'
    return m.senderPhone ? `${base}（${m.senderPhone}）` : base
  }
  return m.senderName || '对方'
}
function peerChar() {
  const d = detail.value
  if (!d) return '服'
  if (d.type === 'INTERNAL') return '员'
  return isCustomer.value ? '服' : '客'
}

function backToList() {
  if (call.value) hangupCall()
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
  if (call.value) hangupCall()
  router.push(isCustomer.value ? '/customer' : '/admin')
}

async function loadAll() {
  await Promise.all([loadChats(), loadNotis()])
  loading.value = false
}

// ---- 员工发起会话 ----
const newChatVisible = ref(false)
const newChat = reactive({ type: 'SERVICE', targetId: null })
const contacts = reactive({ members: [], staff: [] })
async function openNewChat() {
  newChat.type = 'SERVICE'
  newChat.targetId = null
  try {
    const c = await api.get('/chat/contacts')
    contacts.members = c.members || []
    contacts.staff = c.staff || []
    newChatVisible.value = true
  } catch (e) {}
}
async function confirmNewChat() {
  if (!newChat.targetId) return ElMessage.warning(newChat.type === 'SERVICE' ? '请选择顾客' : '请选择店员')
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
    if (newLast !== oldLast || (nd.messages?.length || 0) !== (d.messages?.length || 0)) {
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

// ==================== 语音通话（WebRTC + 轮询信令） ====================
const call = ref(null)
const callPhase = ref('')   // calling 呼叫中 / connecting 接通中 / connected 通话中
const callSeconds = ref(0)
const incoming = ref(null)
let callPollTimer = null, callClock = null, incomingTimer = null, signalSince = 0
let pc = null, localStream = null, remoteAudio = null, pendingCandidates = []

const callStatusText = computed(() => {
  if (!call.value) return ''
  if (callPhase.value === 'calling') return '正在呼叫…'
  if (callPhase.value === 'connecting') return '正在接通…'
  if (callPhase.value === 'connected') {
    const m = String(Math.floor(callSeconds.value / 60)).padStart(2, '0')
    const sec = String(callSeconds.value % 60).padStart(2, '0')
    return `通话中 ${m}:${sec}`
  }
  return '语音通话'
})

async function ensureLocalAudio() {
  if (localStream) return localStream
  if (!navigator.mediaDevices?.getUserMedia) throw new Error('当前浏览器不支持麦克风采集')
  localStream = await navigator.mediaDevices.getUserMedia({ audio: true })
  return localStream
}
function createPeer() {
  if (pc) return pc
  pc = new RTCPeerConnection({ iceServers: [] })
  if (localStream) localStream.getTracks().forEach(t => pc.addTrack(t, localStream))
  pc.onicecandidate = e => { if (e.candidate) sendSignal({ type: 'candidate', candidate: e.candidate }) }
  pc.ontrack = e => {
    if (!remoteAudio) {
      remoteAudio = new Audio()
      remoteAudio.autoplay = true
      remoteAudio.style.display = 'none'
      document.body.appendChild(remoteAudio)
    }
    remoteAudio.srcObject = e.streams[0]
    remoteAudio.play().catch(() => {})
  }
  pc.onconnectionstatechange = () => {
    if (!pc) return
    if (pc.connectionState === 'connected') {
      callPhase.value = 'connected'
      if (!callClock) callClock = setInterval(() => { callSeconds.value++ }, 1000)
    } else if (pc.connectionState === 'failed') {
      ElMessage.warning('语音连接失败，请检查网络后重试')
      hangupCall()
    }
  }
  return pc
}
async function sendSignal(obj) {
  if (!call.value) return
  try { await api.post(`/chat/calls/${call.value.id}/signals`, { payload: JSON.stringify(obj) }, { silent: true }) } catch (e) {}
}
async function flushCandidates() {
  if (!pc) return
  for (const c of pendingCandidates) { try { await pc.addIceCandidate(c) } catch (e) {} }
  pendingCandidates = []
}
async function handleSignal(sig) {
  if (sig.type === 'offer') {
    if (!pc) { await ensureLocalAudio(); createPeer() }
    await pc.setRemoteDescription(new RTCSessionDescription(sig.sdp))
    await flushCandidates()
    const ans = await pc.createAnswer()
    await pc.setLocalDescription(ans)
    await sendSignal({ type: 'answer', sdp: pc.localDescription })
  } else if (sig.type === 'answer') {
    if (!pc) return
    await pc.setRemoteDescription(new RTCSessionDescription(sig.sdp))
    await flushCandidates()
  } else if (sig.type === 'candidate') {
    if (pc && pc.remoteDescription && pc.remoteDescription.type) {
      try { await pc.addIceCandidate(sig.candidate) } catch (e) {}
    } else {
      pendingCandidates.push(sig.candidate)
    }
  }
}
async function callerStartRtc() {
  if (pc) return
  try { await ensureLocalAudio() } catch (e) {}
  createPeer()
  const offer = await pc.createOffer()
  await pc.setLocalDescription(offer)
  await sendSignal({ type: 'offer', sdp: pc.localDescription })
}
function stopCallPolling() {
  if (callPollTimer) { clearInterval(callPollTimer); callPollTimer = null }
  if (callClock) { clearInterval(callClock); callClock = null }
}
function releaseMedia() {
  if (localStream) { localStream.getTracks().forEach(t => t.stop()); localStream = null }
}
function releaseCall() {
  stopCallPolling()
  if (pc) { try { pc.close() } catch (e) {} pc = null }
  releaseMedia()
  if (remoteAudio) { try { remoteAudio.pause() } catch (e) {} remoteAudio.srcObject = null; remoteAudio.remove(); remoteAudio = null }
  pendingCandidates = []
  call.value = null; callPhase.value = ''; callSeconds.value = 0; signalSince = 0
}
function finishCall(msg) {
  releaseCall()
  if (msg) ElMessage.info(msg)
}
const END_STATUS = ['REJECTED', 'ENDED', 'CANCELED', 'MISSED']
async function pollCall() {
  const cur = call.value
  if (!cur) return
  try {
    const n = await api.get(`/chat/calls/${cur.id}`, { silent: true })
    if (!call.value || call.value.id !== cur.id) return
    call.value = n
    if (n.status === 'ACCEPTED') {
      if (callPhase.value === 'calling') callPhase.value = 'connecting'
      if (n.isCaller && !pc) { callPhase.value = 'connecting'; await callerStartRtc() }
    } else if (END_STATUS.includes(n.status)) {
      const msg = n.status === 'REJECTED' ? '对方已拒绝通话' : n.status === 'MISSED' ? '对方无人接听' : (n.status === 'CANCELED' ? '对方已取消通话' : '通话已结束')
      finishCall(msg)
      return
    }
    const sigs = await api.get(`/chat/calls/${n.id}/signals`, { params: { afterId: signalSince }, silent: true })
    for (const s of sigs || []) {
      signalSince = Math.max(signalSince, s.id)
      if (s.own) continue
      try { await handleSignal(JSON.parse(s.payload)) } catch (e) {}
    }
  } catch (e) {}
}
function startCallPolling() {
  stopCallPolling()
  callPollTimer = setInterval(pollCall, 1000)
}
async function startCall() {
  if (call.value || incoming.value || detail.value?.source !== 'chat') return
  if (!('RTCPeerConnection' in window)) return ElMessage.warning('当前浏览器不支持语音通话')
  try { await ensureLocalAudio() } catch (e) { return ElMessage.error('无法使用麦克风，请检查浏览器权限或录音设备') }
  try {
    const c = await api.post('/chat/calls', { conversationId: detail.value.id })
    signalSince = 0
    call.value = c
    callPhase.value = 'calling'
    startCallPolling()
  } catch (e) { releaseMedia() }
}
async function hangupCall() {
  const c = call.value
  if (!c) return
  stopCallPolling()
  try { await api.post(`/chat/calls/${c.id}/end`, {}, { silent: true }) } catch (e) {}
  releaseCall()
}
async function pollIncoming() {
  if (call.value || incoming.value || document.hidden) return
  try {
    const list = await api.get('/chat/calls/incoming', { silent: true })
    if (Array.isArray(list) && list.length && !call.value && !incoming.value) incoming.value = list[0]
  } catch (e) {}
}
async function acceptIncoming() {
  const inc = incoming.value
  if (!inc) return
  try { await ensureLocalAudio() } catch (e) { return ElMessage.error('无法使用麦克风，请检查浏览器权限或录音设备') }
  try {
    const c = await api.post(`/chat/calls/${inc.id}/accept`)
    incoming.value = null
    if (detail.value?.source !== 'chat' || detail.value?.id !== c.conversationId) {
      try {
        const d = await api.get(`/chat/conversations/${c.conversationId}`)
        d.source = 'chat'
        d.category = d.type === 'INTERNAL' ? 'internal' : 'service'
        detail.value = d
        activeKey.value = 'chat-' + c.conversationId
      } catch (e) {}
    }
    signalSince = 0
    call.value = c
    callPhase.value = 'connecting'
    createPeer()
    startCallPolling()
  } catch (e) { releaseMedia() }
}
async function rejectIncoming() {
  const inc = incoming.value
  if (!inc) return
  incoming.value = null
  try { await api.post(`/chat/calls/${inc.id}/reject`, {}, { silent: true }) } catch (e) {}
}

onMounted(async () => {
  detailTimer = setInterval(pollDetail, 4000)
  listTimer = setInterval(pollChats, 5000)
  incomingTimer = setInterval(pollIncoming, 2000)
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
  if (incomingTimer) clearInterval(incomingTimer)
  if (call.value) hangupCall()
  releaseCall()
})
</script>

<style scoped>
.msg-page { min-height: 100vh; display: flex; flex-direction: column; background: #eef4f3; }
.msg-header { background: linear-gradient(90deg, #0d3a36 0%, #14524c 60%, #1f6a62 100%); color: #fff; position: sticky; top: 0; z-index: 20; box-shadow: 0 2px 12px rgba(13, 58, 54, .18); }
.msg-header-inner { max-width: 1080px; margin: 0 auto; height: 54px; padding: 0 14px; display: flex; align-items: center; justify-content: space-between; gap: 10px; }
.hd-btn { background: rgba(255, 255, 255, .14); color: #fff; border: 1px solid rgba(255, 255, 255, .38); border-radius: 16px; padding: 5px 12px; font-size: 12.5px; cursor: pointer; white-space: nowrap; }
.hd-btn:disabled { opacity: .45; cursor: default; }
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

.conv-detail { flex: 1; min-width: 0; background: #fff; border: 1px solid #e3efed; border-radius: 14px; box-shadow: 0 2px 12px rgba(20, 82, 76, .06); display: flex; flex-direction: column; min-height: 0; overflow: hidden; }
.detail-head { display: flex; align-items: center; gap: 10px; padding: 12px 16px; border-bottom: 1px solid #e8f2f0; background: #f8fcfb; flex: none; }
.detail-avatar { width: 36px; height: 36px; border-radius: 10px; font-size: 14px; }
.detail-back { display: none; background: #eef7f5; color: #14524c; border: 1px solid #d9eae7; border-radius: 14px; padding: 5px 10px; font-size: 12.5px; cursor: pointer; flex: none; }
.detail-title { display: flex; flex-direction: column; gap: 2px; min-width: 0; }
.detail-title b { font-size: 15px; color: #123f3a; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.call-btn { margin-left: auto; flex: none; background: #e8f4f1; color: #14524c; border: 1px solid #bfded8; border-radius: 16px; padding: 6px 14px; font-size: 12.5px; font-weight: 700; cursor: pointer; white-space: nowrap; }
.call-btn:hover { background: #d8ede8; }
.call-btn:disabled { opacity: .5; cursor: not-allowed; }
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
.chat-input { flex: none; display: flex; align-items: flex-end; gap: 8px; padding: 10px 14px 12px; border-top: 1px solid #edf4f3; background: #fff; }
.chat-input .el-textarea { flex: 1; }
.chat-input .el-textarea__inner { border-radius: 12px; font-size: 13.5px; line-height: 1.6; padding: 8px 12px; }
.chat-input .el-button { flex: none; height: 36px; }
.call-bar { flex: none; display: flex; align-items: center; justify-content: space-between; gap: 10px; padding: 10px 14px; background: #f0f9f6; border-top: 1px solid #d9ece7; }
.call-bar.connected { background: #e6f6ef; }
.call-info { display: flex; align-items: center; gap: 10px; min-width: 0; }
.call-dot { flex: none; width: 10px; height: 10px; border-radius: 50%; background: #2f9a86; animation: callPulse 1.2s ease-in-out infinite; }
.call-bar.connected .call-dot { animation: none; background: #1f9d55; }
@keyframes callPulse { 0%, 100% { opacity: .35; transform: scale(.85); } 50% { opacity: 1; transform: scale(1.1); } }
.call-peer { font-size: 13.5px; font-weight: 700; color: #12433d; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.call-sub { font-size: 11.5px; color: #6b7d79; margin-top: 2px; }

.incoming-mask { position: fixed; inset: 0; z-index: 3000; background: rgba(10, 34, 31, .45); display: flex; align-items: center; justify-content: center; padding: 20px; }
.incoming-card { width: 100%; max-width: 330px; background: #fff; border-radius: 18px; padding: 26px 22px 20px; text-align: center; box-shadow: 0 18px 48px rgba(8, 40, 36, .28); animation: incomingIn .18s ease-out; }
@keyframes incomingIn { from { opacity: 0; transform: translateY(10px) scale(.97); } to { opacity: 1; transform: none; } }
.incoming-avatar { width: 58px; height: 58px; margin: 0 auto 12px; border-radius: 50%; background: #14524c; color: #fff; font-size: 22px; font-weight: 800; display: flex; align-items: center; justify-content: center; }
.incoming-title { font-size: 16px; font-weight: 700; color: #123f3a; line-height: 1.5; }
.incoming-sub { font-size: 12px; color: #84938f; margin-top: 6px; }
.incoming-actions { display: flex; gap: 12px; justify-content: center; margin-top: 20px; }
.incoming-actions .el-button { min-width: 96px; height: 40px; }

.new-chat-dialog { display: flex; flex-direction: column; gap: 12px; }
.new-chat-dialog .muted { font-size: 12px; line-height: 1.6; margin: 0; }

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
  .call-btn { padding: 5px 10px; font-size: 12px; }
  .call-bar { padding: 8px 10px; }
}
</style>
