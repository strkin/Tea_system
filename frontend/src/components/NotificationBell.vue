<template>
  <span class="noti-wrap">
    <el-badge :value="unread" :hidden="unread === 0" :max="99">
      <button type="button" class="bell" @click="go">消息</button>
    </el-badge>
  </span>
</template>

<script setup>
import { ref, onMounted, onBeforeUnmount } from 'vue'
import { useRouter } from 'vue-router'
import api from '../api'

const router = useRouter()
const unread = ref(0)
let timer = null

async function loadUnread() {
  try { const r = await api.get('/notifications/unread-count'); unread.value = r.count } catch (e) {}
}
function go() {
  const role = localStorage.getItem('tea_role')
  router.push(role === 'CUSTOMER' ? '/customer/messages' : '/admin/messages')
}
onMounted(() => { loadUnread(); timer = setInterval(loadUnread, 30000) })
onBeforeUnmount(() => { if (timer) clearInterval(timer) })
</script>

<style scoped>
.noti-wrap { display: inline-flex; align-items: center; margin-right: 8px; }
.bell { background: rgba(255, 255, 255, .14); color: #fff; border: 1px solid rgba(255, 255, 255, .45); border-radius: 14px; padding: 4px 12px; font-size: 12px; cursor: pointer; line-height: 1.5; }
.bell:hover { background: rgba(255, 255, 255, .24); }
</style>
