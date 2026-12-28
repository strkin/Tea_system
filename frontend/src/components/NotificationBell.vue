<template>
  <span class="noti-wrap">
    <el-badge :value="unread" :hidden="unread === 0" :max="99">
      <el-button size="small" class="bell" @click="open">消息</el-button>
    </el-badge>
    <el-dialog v-model="visible" title="消息通知" width="580px">
      <div class="noti-head">
        <span class="muted">未读 {{ unread }} 条 / 共 {{ list.length }} 条</span>
        <el-button size="small" :disabled="unread === 0" @click="readAll">全部标为已读</el-button>
      </div>
      <div v-if="!list.length" class="muted" style="text-align:center;padding:26px 0">暂无消息</div>
      <div v-for="n in list" :key="n.id" class="noti-item" :class="{ unread: n.readFlag === 0 }" @click="markRead(n)">
        <div class="noti-title">
          <span><el-tag v-if="n.readFlag === 0" size="small" type="warning" style="margin-right:6px">未读</el-tag>{{ n.title }}</span>
          <span class="muted" style="font-weight:400">{{ n.createdAt }}</span>
        </div>
        <div class="noti-content">{{ n.content }}</div>
      </div>
      <p class="muted" style="margin-top:10px">系统每 60 秒自动检查开场提醒、释放提醒、超时占用与存茶临期；也可由员工在运营台手动触发检查。</p>
    </el-dialog>
  </span>
</template>

<script setup>
import { ref, onMounted, onBeforeUnmount } from 'vue'
import api from '../api'

const visible = ref(false), list = ref([]), unread = ref(0)
let timer = null
async function loadUnread() { try { const r = await api.get('/notifications/unread-count'); unread.value = r.count } catch (e) {} }
async function loadList() { try { list.value = await api.get('/notifications') } catch (e) {} }
async function open() { await loadList(); visible.value = true; unread.value = list.value.filter(n => n.readFlag === 0).length }
async function markRead(n) {
  if (n.readFlag === 0) { await api.post(`/notifications/${n.id}/read`); n.readFlag = 1; unread.value = Math.max(0, unread.value - 1) }
}
async function readAll() { await api.post('/notifications/read-all'); list.value.forEach(n => n.readFlag = 1); unread.value = 0 }
onMounted(() => { loadUnread(); timer = setInterval(loadUnread, 30000) })
onBeforeUnmount(() => clearInterval(timer))
</script>

<style scoped>
.noti-wrap { display: inline-flex; align-items: center; margin-right: 8px; }
.bell { background: rgba(255, 255, 255, .14); color: #fff; border: 1px solid rgba(255, 255, 255, .45); }
.noti-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 8px; }
.noti-item { border: 1px solid #e2ecea; border-radius: 8px; padding: 9px 12px; margin-bottom: 8px; cursor: pointer; background: #fbfdfd; }
.noti-item.unread { border-color: #e6b45c; background: #fffaf0; }
.noti-title { display: flex; justify-content: space-between; font-size: 13px; font-weight: 700; color: #14524c; gap: 10px; }
.noti-content { font-size: 12.5px; color: #3c4a47; line-height: 1.7; margin-top: 5px; }
</style>
