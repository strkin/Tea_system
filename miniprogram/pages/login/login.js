/**
 * 登录 / 注册 / 找回密码页
 *  - 先读取 /api/pay/config，按 loginMode 决定 code 的获取方式（登录模式与支付模式相互独立）：
 *      loginMode === 'MOCK'   → 使用本地持久化的稳定设备码（storage key: wx_mock_code）作为 code
 *      loginMode === 'WECHAT' → 使用 wx.login() 获取 code
 *  - /api/auth/wx-login 返回 needBind=true 时展示绑定表单（手机号 + 密码），
 *    提交时重新取 code（真实模式会重新 wx.login 拿新 code）再带 phone/password 调用
 *  - 提供“手机号密码登录”作为备用入口（POST /api/auth/login）
 *  - 注册：/api/auth/sms/send {scene:'REGISTER'} + /api/auth/register，成功后自动登录并尝试绑定当前微信
 *  - 找回密码：/api/auth/sms/send {scene:'RESET'} + /api/auth/password/reset，成功后返回登录面板
 */
const api = require('../../utils/request');
const auth = require('../../utils/auth');
const pay = require('../../utils/pay');

const PHONE_RE = /^1[3-9]\d{9}$/;
const CODE_RE = /^\d{6}$/;

function validPassword(pwd) {
  return typeof pwd === 'string' && pwd.length >= 6 && pwd.length <= 20 && pwd === pwd.trim();
}

Page({
  data: {
    panel: 'wx', // wx 微信登录 | bind 首次绑定 | pwd 手机号密码登录 | register 注册 | reset 找回密码
    loginMock: false, // 登录是否为模拟模式（决定用稳定设备码还是 wx.login 的 code）
    payMock: false, // 支付是否为模拟模式（仅用于页面文案提示）
    modeChip: '演示模式',
    configReady: false,
    configError: '',
    logging: false,
    loadingText: '',
    // 首次绑定表单
    bindPhone: '',
    bindPassword: '',
    bindTip: '首次使用微信登录，请绑定已注册的会员手机号并输入登录密码',
    // 手机号密码登录表单
    account: '',
    password: '',
    // 注册表单
    registerPhone: '',
    registerCode: '',
    registerNickname: '',
    registerPassword: '',
    registerConfirm: '',
    // 找回密码表单
    resetPhone: '',
    resetCode: '',
    resetPassword: '',
    resetConfirm: '',
    // 验证码发送状态（REGISTER / RESET 各自独立倒计时）
    sendingScene: '',
    countdowns: { REGISTER: 0, RESET: 0 }
  },

  onLoad() {
    this._timers = { REGISTER: null, RESET: null };
    // 已有登录态：直接进入首页
    if (auth.isLoggedIn()) {
      wx.switchTab({ url: '/pages/index/index' });
      return;
    }
    this.loadConfig();
  },

  onUnload() {
    this.clearAllTimers();
  },

  clearAllTimers() {
    if (!this._timers) return;
    const scenes = ['REGISTER', 'RESET'];
    for (let i = 0; i < scenes.length; i++) {
      if (this._timers[scenes[i]]) {
        clearInterval(this._timers[scenes[i]]);
        this._timers[scenes[i]] = null;
      }
    }
  },

  /** 读取支付/登录模式配置（失败时可点击重试） */
  loadConfig() {
    this.setData({ configError: '' });
    return pay
      .getPayConfig(true)
      .then((cfg) => {
        const loginMock = cfg.loginMock === true;
        const payMock = cfg.payMock === true;
        let modeChip = '演示模式';
        if (!loginMock && !payMock) modeChip = '微信模式';
        else if (loginMock !== payMock) modeChip = '混合模式';
        this.setData({
          configReady: true,
          loginMock: loginMock,
          payMock: payMock,
          modeChip: modeChip,
          configError: ''
        });
      })
      .catch(() => {
        this.setData({
          configReady: false,
          configError: '无法连接服务，请检查网络或后端服务后重试'
        });
      });
  },

  /** 当前登录模式对应的 code：loginMode=MOCK 用稳定设备码，loginMode=WECHAT 用 wx.login() */
  getLoginCode(cfg) {
    if (cfg && cfg.loginMock === true) {
      return Promise.resolve(auth.getMockCode());
    }
    return new Promise(function (resolve, reject) {
      wx.login({
        success: function (res) {
          if (res && res.code) resolve(res.code);
          else reject({ message: '获取微信登录凭证失败，请重试' });
        },
        fail: function () {
          reject({ message: '微信登录失败，请检查微信授权后重试' });
        }
      });
    });
  },

  showError(e, fallback) {
    const message = (e && e.message) || fallback || '操作失败，请重试';
    wx.showToast({ title: message, icon: 'none', duration: 2400 });
  },

  /** 登录/绑定成功后的统一处理：保存登录态并进入首页 */
  finishLogin(res) {
    if (!res || !res.token) {
      this.setData({ logging: false, loadingText: '' });
      this.showError(null, '登录失败：服务端未返回登录凭证');
      return;
    }
    if (res.role && res.role !== 'CUSTOMER') {
      this.setData({ logging: false, loadingText: '' });
      wx.showModal({
        title: '无法登录',
        content: '该账号不是顾客账号，请使用会员手机号登录。',
        showCancel: false,
        confirmText: '知道了'
      });
      return;
    }
    auth.saveLogin(res);
    wx.showToast({ title: '登录成功', icon: 'success', duration: 700 });
    this.setData({ loadingText: '正在进入…' });
    setTimeout(() => {
      wx.switchTab({
        url: '/pages/index/index',
        fail: () => {
          this.setData({ logging: false, loadingText: '' });
          this.showError(null, '页面跳转失败，请重试');
        }
      });
    }, 450);
  },

  /** 微信一键登录 */
  onWxLogin() {
    if (this.data.logging) return;
    if (!this.data.configReady) {
      this.loadConfig();
      return;
    }
    this.setData({ logging: true, loadingText: '正在登录…' });
    // 先读取配置，再按模式取 code
    pay
      .getPayConfig()
      .then((cfg) => {
        this.setData({ loginMock: cfg.loginMock === true, payMock: cfg.payMock === true });
        return this.getLoginCode(cfg).then(function (code) {
          return api.post('/api/auth/wx-login', { code: code }, { silent: true });
        });
      })
      .then((res) => {
        if (res && res.needBind) {
          // 首次使用：展示绑定表单（此时尚未登录）
          this.setData({
            panel: 'bind',
            logging: false,
            loadingText: '',
            bindPhone: '',
            bindPassword: '',
            loginMock: res.mock === true || this.data.loginMock,
            bindTip: '首次使用微信登录，请绑定已注册的会员手机号并输入登录密码'
          });
          return;
        }
        this.finishLogin(res);
      })
      .catch((e) => {
        this.setData({ logging: false, loadingText: '' });
        this.showError(e, '微信登录失败，请稍后重试');
      });
  },

  /** 绑定表单：重新取 code（真实模式重新 wx.login）后带 phone/password 再调 wx-login */
  onBindSubmit() {
    if (this.data.logging) return;
    const phone = String(this.data.bindPhone || '').trim();
    const password = String(this.data.bindPassword || '');
    if (!PHONE_RE.test(phone)) {
      wx.showToast({ title: '请输入正确的 11 位手机号', icon: 'none' });
      return;
    }
    if (!password) {
      wx.showToast({ title: '请输入登录密码', icon: 'none' });
      return;
    }
    this.setData({ logging: true, loadingText: '正在绑定…' });
    pay
      .getPayConfig()
      .then((cfg) => {
        // 提交时重新获取 code：mock 模式为同一稳定设备码，真实模式为新的 wx.login code
        return this.getLoginCode(cfg).then(function (code) {
          return api.post(
            '/api/auth/wx-login',
            { code: code, phone: phone, password: password },
            { silent: true }
          );
        });
      })
      .then((res) => {
        if (res && res.needBind) {
          this.setData({ logging: false, loadingText: '' });
          this.showError(null, '绑定失败，请检查手机号与密码');
          return;
        }
        this.finishLogin(res);
      })
      .catch((e) => {
        this.setData({ logging: false, loadingText: '' });
        this.showError(e, '绑定失败，请检查手机号与密码');
      });
  },

  /** 普通手机号密码登录 */
  onPwdSubmit() {
    if (this.data.logging) return;
    const account = String(this.data.account || '').trim();
    const password = String(this.data.password || '');
    if (!PHONE_RE.test(account)) {
      wx.showToast({ title: '请输入正确的 11 位手机号', icon: 'none' });
      return;
    }
    if (!password) {
      wx.showToast({ title: '请输入登录密码', icon: 'none' });
      return;
    }
    this.setData({ logging: true, loadingText: '正在登录…' });
    api
      .post('/api/auth/login', { account: account, password: password }, { silent: true })
      .then((res) => {
        this.finishLogin(res);
      })
      .catch((e) => {
        this.setData({ logging: false, loadingText: '' });
        this.showError(e, '登录失败，请检查手机号与密码');
      });
  },

  // ---------- 验证码（注册 / 找回密码共用，按场景独立倒计时） ----------
  startCountdown(scene, seconds) {
    const key = 'countdowns.' + scene;
    const total = Math.max(Number(seconds) || 60, 1);
    if (this._timers && this._timers[scene]) clearInterval(this._timers[scene]);
    this.setData({ [key]: total });
    if (!this._timers) this._timers = { REGISTER: null, RESET: null };
    this._timers[scene] = setInterval(() => {
      const next = Math.max((this.data.countdowns[scene] || 0) - 1, 0);
      this.setData({ [key]: next });
      if (next <= 0) {
        clearInterval(this._timers[scene]);
        this._timers[scene] = null;
      }
    }, 1000);
  },

  onSendSmsCode(e) {
    if (this.data.sendingScene) return;
    const scene = e.currentTarget.dataset.scene === 'RESET' ? 'RESET' : 'REGISTER';
    if ((this.data.countdowns[scene] || 0) > 0) return;
    const phone = String(scene === 'REGISTER' ? this.data.registerPhone : this.data.resetPhone).trim();
    if (!PHONE_RE.test(phone)) {
      wx.showToast({ title: '请输入正确的 11 位手机号', icon: 'none' });
      return;
    }
    this.setData({ sendingScene: scene });
    const codeField = scene === 'REGISTER' ? 'registerCode' : 'resetCode';
    api
      .post('/api/auth/sms/send', { phone: phone, scene: scene }, { silent: true })
      .then((res) => {
        const patch = { sendingScene: '' };
        if (res && res.devCode) {
          patch[codeField] = res.devCode;
          wx.showToast({ title: '验证码已发送，演示验证码已填入', icon: 'none', duration: 2200 });
        } else {
          wx.showToast({ title: '验证码已发送，请查收短信', icon: 'none', duration: 2000 });
        }
        this.setData(patch);
        this.startCountdown(scene, (res && res.resendAfter) || 60);
      })
      .catch((err) => {
        this.setData({ sendingScene: '' });
        if (err && err.code === 401) return;
        this.showError(err, '验证码发送失败，请稍后重试');
      });
  },

  // ---------- 注册 ----------
  onRegisterSubmit() {
    if (this.data.logging) return;
    const phone = String(this.data.registerPhone || '').trim();
    const code = String(this.data.registerCode || '').trim();
    const nickname = String(this.data.registerNickname || '').trim();
    const password = String(this.data.registerPassword || '');
    const confirm = String(this.data.registerConfirm || '');
    if (!PHONE_RE.test(phone)) {
      wx.showToast({ title: '请输入正确的 11 位手机号', icon: 'none' });
      return;
    }
    if (!CODE_RE.test(code)) {
      wx.showToast({ title: '请输入 6 位数字验证码', icon: 'none' });
      return;
    }
    if (!validPassword(password)) {
      wx.showToast({ title: '密码需为 6~20 位且不含首尾空格', icon: 'none' });
      return;
    }
    if (password !== confirm) {
      wx.showToast({ title: '两次输入的密码不一致', icon: 'none' });
      return;
    }
    if (nickname.length > 30) {
      wx.showToast({ title: '昵称不能超过 30 个字', icon: 'none' });
      return;
    }
    this.setData({ logging: true, loadingText: '正在注册…' });
    const body = { phone: phone, code: code, password: password };
    if (nickname) body.nickname = nickname;
    api
      .post('/api/auth/register', body, { silent: true })
      .then((res) => {
        // 注册成功自动登录；同时尝试把当前微信绑定到新会员，便于下次一键登录
        return this.bindWechatAfterRegister(phone, password).then((bound) => {
          if (bound && bound.token) {
            this.finishLogin(bound);
          } else {
            this.finishLogin(res);
          }
        });
      })
      .catch((e) => {
        this.setData({ logging: false, loadingText: '' });
        this.showError(e, '注册失败，请检查验证码后重试');
      });
  },

  /** 注册后静默完成 openid 绑定（失败不影响已成功的注册登录） */
  bindWechatAfterRegister(phone, password) {
    return pay
      .getPayConfig()
      .then((cfg) => this.getLoginCode(cfg))
      .then((code) => api.post('/api/auth/wx-login', { code: code, phone: phone, password: password }, { silent: true }))
      .catch(() => null);
  },

  // ---------- 找回密码 ----------
  onResetSubmit() {
    if (this.data.logging) return;
    const phone = String(this.data.resetPhone || '').trim();
    const code = String(this.data.resetCode || '').trim();
    const newPassword = String(this.data.resetPassword || '');
    const confirm = String(this.data.resetConfirm || '');
    if (!PHONE_RE.test(phone)) {
      wx.showToast({ title: '请输入正确的 11 位手机号', icon: 'none' });
      return;
    }
    if (!CODE_RE.test(code)) {
      wx.showToast({ title: '请输入 6 位数字验证码', icon: 'none' });
      return;
    }
    if (!validPassword(newPassword)) {
      wx.showToast({ title: '新密码需为 6~20 位且不含首尾空格', icon: 'none' });
      return;
    }
    if (newPassword !== confirm) {
      wx.showToast({ title: '两次输入的新密码不一致', icon: 'none' });
      return;
    }
    this.setData({ logging: true, loadingText: '正在重置…' });
    api
      .post('/api/auth/password/reset', { phone: phone, code: code, newPassword: newPassword }, { silent: true })
      .then(() => {
        wx.showToast({ title: '密码已重置，请用新密码登录', icon: 'none', duration: 2000 });
        this.setData({
          logging: false,
          loadingText: '',
          panel: 'pwd',
          account: phone,
          password: '',
          resetCode: '',
          resetPassword: '',
          resetConfirm: ''
        });
      })
      .catch((e) => {
        this.setData({ logging: false, loadingText: '' });
        this.showError(e, '重置失败，请检查验证码后重试');
      });
  },

  // ---------- 输入与面板切换 ----------
  onBindPhoneInput(e) {
    this.setData({ bindPhone: e.detail.value });
  },
  onBindPasswordInput(e) {
    this.setData({ bindPassword: e.detail.value });
  },
  onAccountInput(e) {
    this.setData({ account: e.detail.value });
  },
  onPasswordInput(e) {
    this.setData({ password: e.detail.value });
  },
  onRegisterPhoneInput(e) {
    this.setData({ registerPhone: e.detail.value });
  },
  onRegisterCodeInput(e) {
    this.setData({ registerCode: e.detail.value });
  },
  onRegisterNicknameInput(e) {
    this.setData({ registerNickname: e.detail.value });
  },
  onRegisterPasswordInput(e) {
    this.setData({ registerPassword: e.detail.value });
  },
  onRegisterConfirmInput(e) {
    this.setData({ registerConfirm: e.detail.value });
  },
  onResetPhoneInput(e) {
    this.setData({ resetPhone: e.detail.value });
  },
  onResetCodeInput(e) {
    this.setData({ resetCode: e.detail.value });
  },
  onResetPasswordInput(e) {
    this.setData({ resetPassword: e.detail.value });
  },
  onResetConfirmInput(e) {
    this.setData({ resetConfirm: e.detail.value });
  },
  showPanel(e) {
    if (this.data.logging) return;
    const panel = e.currentTarget.dataset.panel;
    if (panel === 'wx' || panel === 'pwd' || panel === 'bind' || panel === 'register' || panel === 'reset') {
      this.setData({ panel: panel });
    }
  }
});
