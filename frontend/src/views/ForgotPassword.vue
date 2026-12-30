<template>
  <div class="login-bg">
    <div class="login-card">
      <div class="logo">茶</div>
      <h1>共享茶室包厢计时收费系统</h1>
      <p class="sub">找回密码 · 通过注册手机号验证身份后设置新密码</p>

      <el-form :model="form" label-position="top" class="mt12" @submit.prevent="doReset">
        <el-form-item label="注册手机号">
          <el-input v-model="form.phone" maxlength="11" placeholder="请输入注册时使用的手机号" size="large" clearable />
        </el-form-item>
        <el-form-item label="短信验证码">
          <div class="code-row">
            <el-input v-model="form.code" maxlength="6" placeholder="6 位数字验证码" size="large" clearable />
            <el-button size="large" class="code-btn" :disabled="countdown > 0 || sendingCode" :loading="sendingCode" @click="sendCode">
              {{ countdown > 0 ? countdown + ' 秒后重发' : '获取验证码' }}
            </el-button>
          </div>
        </el-form-item>
        <el-form-item label="新密码">
          <el-input v-model="form.newPassword" type="password" show-password maxlength="20" placeholder="6~20 位新密码" size="large" />
        </el-form-item>
        <el-form-item label="确认新密码">
          <el-input v-model="form.confirm" type="password" show-password maxlength="20" placeholder="请再次输入新密码" size="large" @keyup.enter="doReset" />
        </el-form-item>
        <el-button type="primary" size="large" class="login-btn" :loading="submitting" @click="doReset">重置密码</el-button>
      </el-form>
      <div class="back-row">
        <el-button text class="back-btn" @click="goLogin">‹ 返回登录</el-button>
      </div>
      <div class="page-hint">验证码将发送至注册手机号；重置成功后原登录状态将失效，请使用新密码重新登录。</div>
    </div>
  </div>
</template>

<script setup>
import { reactive, ref, onBeforeUnmount } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import api from '../api'

const router = useRouter()
const form = reactive({ phone: '', code: '', newPassword: '', confirm: '' })
const submitting = ref(false)
const sendingCode = ref(false)
const countdown = ref(0)
let codeTimer = null
const PHONE_RE = /^1[3-9]\d{9}$/

function validPhone(phone) {
  if (!PHONE_RE.test(String(phone || '').trim())) {
    ElMessage.warning('请输入正确的 11 位手机号')
    return false
  }
  return true
}

function validPassword(pwd) {
  if (!pwd || pwd.length < 6 || pwd.length > 20) {
    ElMessage.warning('新密码长度需为 6~20 位')
    return false
  }
  if (pwd !== pwd.trim()) {
    ElMessage.warning('新密码不能包含首尾空格')
    return false
  }
  return true
}

function startCountdown(seconds) {
  if (codeTimer) clearInterval(codeTimer)
  countdown.value = Math.max(Number(seconds) || 60, 1)
  codeTimer = setInterval(() => {
    countdown.value -= 1
    if (countdown.value <= 0) {
      countdown.value = 0
      clearInterval(codeTimer)
      codeTimer = null
    }
  }, 1000)
}

async function sendCode() {
  if (countdown.value > 0 || sendingCode.value) return
  const phone = String(form.phone || '').trim()
  if (!validPhone(phone)) return
  sendingCode.value = true
  try {
    const data = await api.post('/auth/sms/send', { phone, scene: 'RESET' })
    if (data?.devCode) {
      form.code = data.devCode
      ElMessage.success(`验证码已发送（演示验证码 ${data.devCode} 已自动填入）`)
    } else {
      ElMessage.success('验证码已发送，请查收短信')
    }
    startCountdown(data?.resendAfter || 60)
  } catch (e) { /* 错误提示由 api 拦截器统一处理 */ } finally {
    sendingCode.value = false
  }
}

async function doReset() {
  const phone = form.phone.trim()
  if (!validPhone(phone)) return
  if (!/^\d{6}$/.test(String(form.code || '').trim())) return ElMessage.warning('请输入 6 位数字验证码')
  if (!validPassword(form.newPassword)) return
  if (form.newPassword !== form.confirm) return ElMessage.warning('两次输入的新密码不一致')
  submitting.value = true
  try {
    await api.post('/auth/password/reset', { phone, code: form.code.trim(), newPassword: form.newPassword })
    ElMessage.success('密码已重置，请使用新密码登录')
    router.push({ path: '/login', query: { phone } })
  } catch (e) { /* 错误提示由 api 拦截器统一处理 */ } finally {
    submitting.value = false
  }
}

function goLogin() {
  router.push('/login')
}

onBeforeUnmount(() => {
  if (codeTimer) clearInterval(codeTimer)
})
</script>

<style scoped>
.login-bg { width: 100%; min-height: 100vh; min-height: 100dvh; height: 100vh; height: 100dvh;
  display: flex; align-items: center; justify-content: center; padding: 32px 16px; overflow: auto;
  background: linear-gradient(135deg, #0d3a36 0%, #14524c 45%, #2f7a71 100%);
  background-attachment: fixed; }
.login-card { width: 480px; max-width: 100%; background: #fff; border-radius: 18px; padding: 46px 46px 36px; box-shadow: 0 22px 60px rgba(0, 0, 0, .28); }
.logo { width: 62px; height: 62px; border-radius: 16px; background: #14524c; color: #fff; font-size: 31px; font-weight: 700;
  display: flex; align-items: center; justify-content: center; margin-bottom: 18px; }
h1 { font-size: 26px; line-height: 1.35; margin: 0 0 8px; color: #14524c; letter-spacing: .5px; }
.sub { font-size: 13.5px; color: #7a8885; margin: 0 0 18px; line-height: 1.6; }
.mt12 { margin-top: 16px; }
.login-card :deep(.el-form-item) { margin-bottom: 18px; }
.login-card :deep(.el-form-item__label) { font-size: 14px; padding-bottom: 6px; }
.login-card :deep(.el-input--large .el-input__wrapper) { padding: 4px 14px; }
.login-card :deep(.el-input--large .el-input__inner) { height: 42px; font-size: 15px; }
.login-btn { width: 100%; height: 48px; font-size: 17px; letter-spacing: 3px; margin-top: 6px;
  background: #14524c; border-color: #14524c; border-radius: 10px; }
.login-btn:hover, .login-btn:focus { background: #0d3a36; border-color: #0d3a36; }
.code-row { display: flex; gap: 10px; width: 100%; }
.code-row .el-input { flex: 1; min-width: 0; }
.code-btn { flex: none; min-width: 128px; border-radius: 10px; font-size: 14px; }
.back-row { display: flex; justify-content: center; margin-top: 14px; }
.back-btn { color: #14524c; font-weight: 600; font-size: 14px; }
.page-hint { margin-top: 14px; font-size: 12.5px; color: #7a8885; line-height: 1.7; text-align: center; }
@media (max-width: 520px) {
  .login-bg { padding: 20px 14px; }
  .login-card { width: 100%; padding: 32px 24px 28px; border-radius: 16px; }
  .logo { width: 52px; height: 52px; font-size: 26px; margin-bottom: 14px; }
  h1 { font-size: 22px; }
  .sub { font-size: 12.5px; margin-bottom: 14px; }
  .code-btn { min-width: 112px; padding: 0 10px; font-size: 13px; }
}
</style>
