<template>
  <div class="login-bg">
    <div class="login-card">
      <div class="logo">茶</div>
      <h1>共享茶室包厢计时收费系统</h1>
      <p class="sub">订厢 · 核销 · 计时计费 · 续时换厢 · 储值存茶</p>

      <div class="mode-tabs">
        <button type="button" class="mode-tab" :class="{ active: mode === 'login' }" @click="switchMode('login')">登录</button>
        <button type="button" class="mode-tab" :class="{ active: mode === 'register' }" @click="switchMode('register')">注册</button>
        <button type="button" class="mode-tab" :class="{ active: mode === 'reset' }" @click="switchMode('reset')">找回密码</button>
      </div>

      <!-- 登录 -->
      <template v-if="mode === 'login'">
        <el-form :model="loginForm" @submit.prevent="doLogin" label-position="top" class="mt12">
          <el-form-item label="账号">
            <el-input v-model="loginForm.account" placeholder="员工账号 / 会员手机号" size="large" clearable />
          </el-form-item>
          <el-form-item label="密码">
            <el-input v-model="loginForm.password" type="password" placeholder="请输入密码" size="large" show-password @keyup.enter="doLogin" />
          </el-form-item>
          <el-button type="primary" size="large" class="login-btn" :loading="loading" @click="doLogin">登 录</el-button>
        </el-form>
        <div class="form-links">
          <span @click="switchMode('register')">还没有账号？立即注册</span>
          <span @click="switchMode('reset')">忘记密码？</span>
        </div>
        <div class="demo">
          <div class="demo-title">演示账号（密码均为 123456）</div>
          <div class="flex">
            <el-button size="small" @click="fill('manager')">店长 manager</el-button>
            <el-button size="small" @click="fill('clerk')">店员 clerk</el-button>
            <el-button size="small" @click="fill('13800000001')">顾客 13800000001</el-button>
          </div>
        </div>
      </template>

      <!-- 注册 -->
      <el-form v-else-if="mode === 'register'" :model="regForm" label-position="top" class="mt12" @submit.prevent="doRegister">
        <el-form-item label="手机号">
          <el-input v-model="regForm.phone" maxlength="11" placeholder="请输入 11 位手机号" size="large" clearable />
        </el-form-item>
        <el-form-item label="短信验证码">
          <div class="code-row">
            <el-input v-model="regForm.code" maxlength="6" placeholder="6 位数字验证码" size="large" clearable />
            <el-button size="large" class="code-btn" :disabled="countdowns.REGISTER > 0 || sendingScene === 'REGISTER'" :loading="sendingScene === 'REGISTER'" @click="sendCode('REGISTER')">
              {{ countdowns.REGISTER > 0 ? countdowns.REGISTER + ' 秒后重发' : '获取验证码' }}
            </el-button>
          </div>
        </el-form-item>
        <el-form-item label="昵称（选填）">
          <el-input v-model="regForm.nickname" maxlength="30" placeholder="不填默认“茶友+手机尾号”" size="large" clearable />
        </el-form-item>
        <el-form-item label="设置密码">
          <el-input v-model="regForm.password" type="password" show-password maxlength="20" placeholder="6~20 位密码" size="large" />
        </el-form-item>
        <el-form-item label="确认密码">
          <el-input v-model="regForm.confirm" type="password" show-password maxlength="20" placeholder="请再次输入密码" size="large" @keyup.enter="doRegister" />
        </el-form-item>
        <el-button type="primary" size="large" class="login-btn" :loading="submitting" @click="doRegister">注 册</el-button>
      </el-form>
      <div v-if="mode === 'register'" class="form-links single"><span @click="switchMode('login')">已有账号？返回登录</span></div>

      <!-- 找回密码 -->
      <template v-else>
        <el-form :model="resetForm" label-position="top" class="mt12" @submit.prevent="doReset">
          <el-form-item label="注册手机号">
            <el-input v-model="resetForm.phone" maxlength="11" placeholder="请输入注册时使用的手机号" size="large" clearable />
          </el-form-item>
          <el-form-item label="短信验证码">
            <div class="code-row">
              <el-input v-model="resetForm.code" maxlength="6" placeholder="6 位数字验证码" size="large" clearable />
              <el-button size="large" class="code-btn" :disabled="countdowns.RESET > 0 || sendingScene === 'RESET'" :loading="sendingScene === 'RESET'" @click="sendCode('RESET')">
                {{ countdowns.RESET > 0 ? countdowns.RESET + ' 秒后重发' : '获取验证码' }}
              </el-button>
            </div>
          </el-form-item>
          <el-form-item label="新密码">
            <el-input v-model="resetForm.newPassword" type="password" show-password maxlength="20" placeholder="6~20 位新密码" size="large" />
          </el-form-item>
          <el-form-item label="确认新密码">
            <el-input v-model="resetForm.confirm" type="password" show-password maxlength="20" placeholder="请再次输入新密码" size="large" @keyup.enter="doReset" />
          </el-form-item>
          <el-button type="primary" size="large" class="login-btn" :loading="submitting" @click="doReset">重置密码</el-button>
        </el-form>
        <div class="form-links single"><span @click="switchMode('login')">想起密码了？返回登录</span></div>
      </template>
      <div class="mode-hint" v-if="mode !== 'login'">
        {{ mode === 'register' ? '注册即成为普通会员（1 级、无折扣），可在小程序与网页端订厢、充值、存茶。' : '验证码将发送至注册手机号；重置成功后原登录状态将失效，需用新密码重新登录。' }}
      </div>
    </div>
  </div>
</template>

<script setup>
import { reactive, ref, onBeforeUnmount } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import api from '../api'

const router = useRouter()
const mode = ref('login')
const loading = ref(false)
const submitting = ref(false)
const sendingScene = ref('')
const countdowns = reactive({ REGISTER: 0, RESET: 0 })
const timers = { REGISTER: null, RESET: null }
const PHONE_RE = /^1[3-9]\d{9}$/

const loginForm = reactive({ account: '', password: '' })
const regForm = reactive({ phone: '', code: '', nickname: '', password: '', confirm: '' })
const resetForm = reactive({ phone: '', code: '', newPassword: '', confirm: '' })

function fill(account) {
  loginForm.account = account
  loginForm.password = '123456'
}

function switchMode(next) {
  if (submitting.value || loading.value) return
  mode.value = next
}

function applyLogin(data) {
  localStorage.setItem('tea_token', data.token)
  localStorage.setItem('tea_role', data.role)
  localStorage.setItem('tea_name', data.name)
  localStorage.setItem('tea_member_id', data.memberId || '')
  localStorage.setItem('tea_user_id', data.userId || '')
  router.push(data.role === 'CUSTOMER' ? '/customer' : data.role === 'CUSTOMER_SERVICE' ? '/admin/messages' : '/admin')
}

async function doLogin() {
  if (!loginForm.account || !loginForm.password) return ElMessage.warning('请输入账号和密码')
  loading.value = true
  try {
    const data = await api.post('/auth/login', loginForm)
    ElMessage.success('欢迎，' + data.name)
    applyLogin(data)
  } catch (e) { /* 错误提示由 api 拦截器统一处理 */ } finally {
    loading.value = false
  }
}

function validPhone(phone) {
  if (!PHONE_RE.test(String(phone || '').trim())) {
    ElMessage.warning('请输入正确的 11 位手机号')
    return false
  }
  return true
}

function validPassword(pwd, label) {
  if (!pwd || pwd.length < 6 || pwd.length > 20) {
    ElMessage.warning(`${label}长度需为 6~20 位`)
    return false
  }
  if (pwd !== pwd.trim()) {
    ElMessage.warning(`${label}不能包含首尾空格`)
    return false
  }
  return true
}

function startCountdown(scene, seconds) {
  if (timers[scene]) clearInterval(timers[scene])
  countdowns[scene] = Math.max(Number(seconds) || 60, 1)
  timers[scene] = setInterval(() => {
    countdowns[scene] -= 1
    if (countdowns[scene] <= 0) {
      countdowns[scene] = 0
      clearInterval(timers[scene])
      timers[scene] = null
    }
  }, 1000)
}

async function sendCode(scene) {
  const phone = String(scene === 'REGISTER' ? regForm.phone : resetForm.phone).trim()
  if (!validPhone(phone)) return
  if (countdowns[scene] > 0 || sendingScene.value) return
  sendingScene.value = scene
  try {
    const data = await api.post('/auth/sms/send', { phone, scene })
    if (data?.devCode) {
      if (scene === 'REGISTER') regForm.code = data.devCode
      else resetForm.code = data.devCode
      ElMessage.success(`验证码已发送（演示验证码 ${data.devCode} 已自动填入）`)
    } else {
      ElMessage.success('验证码已发送，请查收短信')
    }
    startCountdown(scene, data?.resendAfter || 60)
  } catch (e) { /* 错误提示由 api 拦截器统一处理 */ } finally {
    sendingScene.value = ''
  }
}

async function doRegister() {
  const phone = regForm.phone.trim()
  if (!validPhone(phone)) return
  if (!/^\d{6}$/.test(String(regForm.code || '').trim())) return ElMessage.warning('请输入 6 位数字验证码')
  if (!validPassword(regForm.password, '密码')) return
  if (regForm.password !== regForm.confirm) return ElMessage.warning('两次输入的密码不一致')
  submitting.value = true
  try {
    const data = await api.post('/auth/register', {
      phone, code: regForm.code.trim(), password: regForm.password, nickname: regForm.nickname.trim() || undefined
    })
    ElMessage.success('注册成功，欢迎 ' + data.name)
    applyLogin(data)
  } catch (e) { /* 错误提示由 api 拦截器统一处理 */ } finally {
    submitting.value = false
  }
}

async function doReset() {
  const phone = resetForm.phone.trim()
  if (!validPhone(phone)) return
  if (!/^\d{6}$/.test(String(resetForm.code || '').trim())) return ElMessage.warning('请输入 6 位数字验证码')
  if (!validPassword(resetForm.newPassword, '新密码')) return
  if (resetForm.newPassword !== resetForm.confirm) return ElMessage.warning('两次输入的新密码不一致')
  submitting.value = true
  try {
    await api.post('/auth/password/reset', { phone, code: resetForm.code.trim(), newPassword: resetForm.newPassword })
    ElMessage.success('密码已重置，请使用新密码登录')
    loginForm.account = phone
    loginForm.password = ''
    resetForm.code = ''
    resetForm.newPassword = ''
    resetForm.confirm = ''
    mode.value = 'login'
  } catch (e) { /* 错误提示由 api 拦截器统一处理 */ } finally {
    submitting.value = false
  }
}

onBeforeUnmount(() => {
  for (const scene of ['REGISTER', 'RESET']) {
    if (timers[scene]) clearInterval(timers[scene])
  }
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
.mode-tabs { display: flex; gap: 6px; background: #eef5f3; border-radius: 12px; padding: 4px; margin: 4px 0 18px; }
.mode-tab { flex: 1; border: none; background: transparent; border-radius: 9px; padding: 9px 0; font-size: 14.5px; color: #60706c; cursor: pointer; font-weight: 600; transition: all .15s; }
.mode-tab:hover { color: #14524c; }
.mode-tab.active { background: #fff; color: #14524c; box-shadow: 0 2px 8px rgba(20, 82, 76, .12); }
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
.form-links { display: flex; justify-content: space-between; align-items: center; margin-top: 4px; font-size: 13px; color: #5b6d68; }
.form-links.single { justify-content: center; margin-top: 16px; }
.form-links span { cursor: pointer; color: #14524c; font-weight: 600; }
.form-links span:hover { text-decoration: underline; }
.mode-hint { margin-top: 18px; font-size: 12.5px; color: #7a8885; line-height: 1.7; text-align: center; }
.demo { margin-top: 24px; padding-top: 18px; border-top: 1px dashed #d7e6e3; }
.demo-title { font-size: 13px; color: #7a8885; margin-bottom: 10px; }
.demo .el-button { font-size: 13px; height: 32px; padding: 0 14px; }
@media (max-width: 520px) {
  .login-bg { padding: 20px 14px; }
  .login-card { width: 100%; padding: 32px 24px 28px; border-radius: 16px; }
  .logo { width: 52px; height: 52px; font-size: 26px; margin-bottom: 14px; }
  h1 { font-size: 22px; }
  .sub { font-size: 12.5px; margin-bottom: 14px; }
  .code-btn { min-width: 112px; padding: 0 10px; font-size: 13px; }
}
</style>
