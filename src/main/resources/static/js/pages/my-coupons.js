document.addEventListener("DOMContentLoaded", () => {
  if (!UI.requireLogin("my-coupons")) return;
  const container = document.getElementById("my-coupon-list");
  const tabs = document.getElementById("coupon-tabs");
  let status = "0";

  function firstValue(source, ...keys) {
    for (const key of keys) {
      if (source[key] !== undefined && source[key] !== null) return source[key];
    }
    return undefined;
  }

  function numberValue(value, fallback = null) {
    const parsed = Number(value);
    return Number.isFinite(parsed) ? parsed : fallback;
  }

  // 这里读取的是 user_coupon 与 coupon 联表后的用户券数据。
  function normalizeCoupon(source) {
    source = source && typeof source === "object" ? source : {};
    const nested = source.coupon && typeof source.coupon === "object" ? source.coupon : {};
    const read = (...keys) => firstValue(source, ...keys) ?? firstValue(nested, ...keys);
    return {
      userCouponId: firstValue(source, "userCouponId", "user_coupon_id"),
      couponId: read("couponId", "coupon_id", "id"),
      name: read("name", "title") || "未命名优惠券",
      type: numberValue(read("type"), 1),
      thresholdAmount: numberValue(read("thresholdAmount", "threshold_amount", "threshold"), 0),
      discountAmount: numberValue(read("discountAmount", "discount_amount", "value"), 0),
      useStartTime: read("useStartTime", "use_start_time"),
      expireTime: firstValue(source, "expireTime", "expire_time")
        ?? read("useEndTime", "use_end_time", "expiry"),
      receiveTime: firstValue(source, "receiveTime", "receive_time"),
      useTime: firstValue(source, "useTime", "use_time"),
      orderId: firstValue(source, "orderId", "order_id"),
      userCouponStatus: firstValue(
        source,
        "userCouponStatus",
        "user_coupon_status",
        "usageStatus",
        "usage_status",
        "status",
      ),
    };
  }

  function formatDateTime(value) {
    if (!value) return "未设置";
    return String(value).replace("T", " ").replace(/\.\d+$/, "").slice(0, 16);
  }

  function toTimestamp(value) {
    if (!value) return null;
    const timestamp = Date.parse(String(value).replace(" ", "T"));
    return Number.isNaN(timestamp) ? null : timestamp;
  }

  function usageState(coupon, requestedStatus) {
    const rawStatus = String(coupon.userCouponStatus ?? requestedStatus).toUpperCase();
    const statusMap = {
      "0": 0,
      UNUSED: 0,
      AVAILABLE: 0,
      VALID: 0,
      "1": 1,
      USED: 1,
      "2": 2,
      EXPIRED: 2,
      INVALID: 2,
      OVERDUE: 2,
    };
    let value = statusMap[rawStatus] ?? statusMap[String(requestedStatus)] ?? -1;

    if (value === 0) {
      const now = Date.now();
      const useStart = toTimestamp(coupon.useStartTime);
      const expireTime = toTimestamp(coupon.expireTime);
      if (expireTime !== null && now > expireTime) value = 2;
      else if (useStart !== null && now < useStart) value = 3;
    }

    const stateMap = {
      0: { code: "UNUSED", className: "", label: "可使用", action: "去使用" },
      1: { code: "USED", className: "used", label: "已使用", action: "查看订单" },
      2: { code: "EXPIRED", className: "expired", label: "已过期", action: "不可使用" },
      3: { code: "NOT_STARTED", className: "used", label: "未生效", action: "暂不可用" },
    };
    return stateMap[value] || { code: "UNKNOWN", className: "used", label: "状态异常", action: "不可使用" };
  }

  function card(source, requestedStatus) {
    const coupon = normalizeCoupon(source);
    const state = usageState(coupon, requestedStatus);
    const condition = coupon.type === 2
      ? "无门槛可用"
      : `满 ${UI.money(coupon.thresholdAmount)} 可用`;
    const usePeriod = coupon.useStartTime || coupon.expireTime
      ? `有效期：${formatDateTime(coupon.useStartTime)} 至 ${formatDateTime(coupon.expireTime)}`
      : "使用时间：以优惠券规则为准";
    const displayId = coupon.userCouponId ?? coupon.couponId ?? "未提供";
    const canUse = state.code === "UNUSED" && coupon.couponId !== undefined && coupon.couponId !== null;
    const couponId = encodeURIComponent(String(coupon.couponId ?? ""));
    const userCouponId = encodeURIComponent(String(coupon.userCouponId ?? ""));
    let action = `<button class="button button-light button-sm" disabled>${UI.escapeHtml(state.action)}</button>`;
    if (canUse) {
      const userCouponQuery = coupon.userCouponId === undefined || coupon.userCouponId === null
        ? ""
        : `&userCouponId=${UI.escapeHtml(userCouponId)}`;
      action = `<a class="button button-primary button-sm" href="/page/user/seckill?couponId=${UI.escapeHtml(couponId)}${userCouponQuery}">去使用</a>`;
    } else if (state.code === "USED" && coupon.orderId !== undefined && coupon.orderId !== null) {
      const orderId = encodeURIComponent(String(coupon.orderId));
      action = `<a class="button button-light button-sm" href="/page/user/order-detail?orderId=${UI.escapeHtml(orderId)}">查看订单</a>`;
    }

    const usedDetails = state.code === "USED"
      ? `<p>使用时间：${UI.escapeHtml(formatDateTime(coupon.useTime))}${coupon.orderId === undefined || coupon.orderId === null ? "" : ` · 订单号：${UI.escapeHtml(coupon.orderId)}`}</p>`
      : "";

    return `<article class="coupon-card ${state.className}"><div class="coupon-value"><strong><small>¥</small>${UI.money(coupon.discountAmount)}</strong><span>${UI.escapeHtml(condition)}</span></div><div class="coupon-content"><div><h3>${UI.escapeHtml(coupon.name)}</h3><p>用户券编号：${UI.escapeHtml(displayId)}</p><p>领取时间：${UI.escapeHtml(formatDateTime(coupon.receiveTime))}</p><p>${UI.escapeHtml(usePeriod)}</p>${usedDetails}</div><div class="coupon-bottom"><span class="coupon-limit">${UI.escapeHtml(state.label)}</span>${action}</div></div></article>`;
  }

  function couponArray(result) {
    if (Array.isArray(result)) return result;
    if (Array.isArray(result?.data)) return result.data;
    if (Array.isArray(result?.records)) return result.records;
    if (Array.isArray(result?.list)) return result.list;
    if (Array.isArray(result?.data?.records)) return result.data.records;
    if (Array.isArray(result?.data?.list)) return result.data.list;
    return null;
  }

  async function loadMine() {
    UI.loading(container, "正在加载我的优惠券");
    try {
      // GET /api/coupon/mine?status=... -> #my-coupon-list
      const requestedStatus = status;
      const data = await Api.coupon.mine(requestedStatus);
      if (requestedStatus !== status) return;
      const coupons = couponArray(data);
      if (!coupons) throw new Error("我的优惠券接口未返回有效的 data 数组");
      const emptyText = {
        "0": ["暂无可使用的优惠券", "领取优惠券后会显示在这里。"],
        "1": ["暂无已使用的优惠券", "使用优惠券完成下单后会显示在这里。"],
        "2": ["暂无已过期的优惠券", "过期优惠券会显示在这里。"],
      }[requestedStatus] || ["这里还没有优惠券", "当前状态下暂无记录。"];
      container.innerHTML = coupons.length
        ? coupons.map((coupon) => card(coupon, requestedStatus)).join("")
        : `<div class="empty-state"><span class="empty-icon">${UI.icon("ticket")}</span><h2>${emptyText[0]}</h2><p>${emptyText[1]}</p>${requestedStatus === "0" ? '<a class="button button-primary" href="/page/user/coupons">去领券</a>' : ""}</div>`;
    } catch (error) {
      UI.error(container, error, loadMine);
    }
  }

  tabs.addEventListener("click", (event) => {
    const button = event.target.closest("[data-status]");
    if (!button) return;
    tabs.querySelectorAll(".tab-button").forEach((item) => item.classList.remove("active"));
    button.classList.add("active");
    status = button.dataset.status;
    loadMine();
  });
  loadMine();
});
