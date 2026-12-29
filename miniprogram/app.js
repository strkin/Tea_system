const auth = require('./utils/auth');

App({
  globalData: {
    member: null,
    unread: 0
  },

  onLaunch() {
    // 启动时仅恢复本地缓存的会员信息；登录守卫由各页面 onLoad/onShow 负责
    const user = auth.getUser();
    if (user && user.member) {
      this.globalData.member = user.member;
    }
  },

  onError(err) {
    // 保留全局错误日志，便于在开发者工具控制台排查
    console.error('[app onError]', err);
  }
});
