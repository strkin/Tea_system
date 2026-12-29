/**
 * 底部导航“消息”入口的未读角标
 * tabBar 顺序：0 首页 / 1 订厢 / 2 订单 / 3 消息 / 4 我的
 * 仅在 tabBar 页面调用才会生效，非 tabBar 页面调用会走 fail 回调并被静默忽略。
 */
const MESSAGES_TAB_INDEX = 3;

function setMessagesBadge(count) {
  const n = Number(count) || 0;
  try {
    if (n > 0) {
      wx.setTabBarBadge({
        index: MESSAGES_TAB_INDEX,
        text: n > 99 ? '99+' : String(n),
        fail: function () {}
      });
    } else {
      wx.removeTabBarBadge({
        index: MESSAGES_TAB_INDEX,
        fail: function () {}
      });
    }
  } catch (e) {
    // ignore
  }
}

module.exports = {
  MESSAGES_TAB_INDEX: MESSAGES_TAB_INDEX,
  setMessagesBadge: setMessagesBadge
};
