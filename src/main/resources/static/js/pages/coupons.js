document.addEventListener("DOMContentLoaded", () => {
  const container = document.getElementById("coupon-list");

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

  function booleanValue(value) {
    if (typeof value === "boolean") return value;
    if (typeof value === "number") return value === 1;
    return ["true", "1", "yes", "received"].includes(String(value || "").toLowerCase());
  }

  // 接口主字段按后端返回的 camelCase 读取，同时保留旧字段兼容。
  function normalizeCoupon(source) {
    const remainStock = numberValue(firstValue(source, "remainStock", "remain_stock", "remaining"));
    const totalStock = numberValue(firstValue(source, "totalStock", "total_stock"), remainStock);
    return {
      couponId: firstValue(source, "couponId", "coupon_id", "id"),
      name: firstValue(source, "name", "title") || "未命名优惠券",
      type: numberValue(firstValue(source, "type"), 1),
      thresholdAmount: numberValue(firstValue(source, "thresholdAmount", "threshold_amount", "threshold"), 0),
      discountAmount: numberValue(firstValue(source, "discountAmount", "discount_amount", "value"), 0),
      totalStock,
      remainStock,
      limitPerUser: numberValue(firstValue(source, "limitPerUser", "limit_per_user"), 1),
      receiveStartTime: firstValue(source, "receiveStartTime", "receive_start_time"),
      receiveEndTime: firstValue(source, "receiveEndTime", "receive_end_time"),
      useStartTime: firstValue(source, "useStartTime", "use_start_time"),
      useEndTime: firstValue(source, "useEndTime", "use_end_time", "expiry"),
      status: firstValue(source, "status"),
      received: booleanValue(firstValue(source, "received", "hasReceived", "has_received")),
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

  function pendingKey(couponId) {
    const user = UI.getUser();
    return "smartmall:coupon-claim:" + (user?.userId || user?.username || "") + ":" + couponId;
  }

  function newRequestId() {
    return Array.from(crypto.getRandomValues(new Uint8Array(16)),
      byte => byte.toString(16).padStart(2, "0")).join("");
  }

  function availability(coupon) {
    if (sessionStorage.getItem(pendingKey(coupon.couponId))) {
      return { disabled: false, label: "查询领取结果", statusText: "领取待确认" };
    }
    const now = Date.now();
    const receiveStart = toTimestamp(coupon.receiveStartTime);
    const receiveEnd = toTimestamp(coupon.receiveEndTime);
    const status = String(coupon.status ?? "1").toUpperCase();

    if (coupon.received) return { disabled: true, label: "已领取", statusText: "已领取" };
    if (["0", "UNPUBLISHED"].includes(status)) return { disabled: true, label: "未发布", statusText: "未发布" };
    if (["2", "ENDED", "EXPIRED"].includes(status)) return { disabled: true, label: "已结束", statusText: "已结束" };
    if (["3", "OFF_SHELF", "DISABLED"].includes(status)) return { disabled: true, label: "已下架", statusText: "已下架" };
    if (receiveStart !== null && now < receiveStart) return { disabled: true, label: "未开始", statusText: "等待领取" };
    if (receiveEnd !== null && now > receiveEnd) return { disabled: true, label: "已结束", statusText: "领取已结束" };
    if (coupon.remainStock !== null && coupon.remainStock <= 0) return { disabled: true, label: "已领完", statusText: "库存已领完" };
    return { disabled: false, label: "立即领取", statusText: "可领取" };
  }

  function card(source) {
    const coupon = normalizeCoupon(source);
    const state = availability(coupon);
    const condition = coupon.type === 2
      ? "无门槛可用"
      : `满 ${UI.money(coupon.thresholdAmount)} 可用`;
    const receivePeriod = coupon.receiveStartTime || coupon.receiveEndTime
      ? `领取时间：${formatDateTime(coupon.receiveStartTime)} 至 ${formatDateTime(coupon.receiveEndTime)}`
      : "领取时间：以活动规则为准";
    const usePeriod = coupon.useStartTime || coupon.useEndTime
      ? `使用时间：${formatDateTime(coupon.useStartTime)} 至 ${formatDateTime(coupon.useEndTime)}`
      : "使用时间：以优惠券规则为准";
    const stockText = coupon.remainStock === null
      ? `每人限领 ${UI.money(coupon.limitPerUser)} 张`
      : `剩余 ${UI.money(coupon.remainStock)} / ${UI.money(coupon.totalStock)} 张 · 每人限领 ${UI.money(coupon.limitPerUser)} 张`;
    const disabled = state.disabled || coupon.couponId === undefined || coupon.couponId === null;

    return `<article class="coupon-card ${disabled ? "used" : ""}"><div class="coupon-value"><strong><small>¥</small>${UI.money(coupon.discountAmount)}</strong><span>${UI.escapeHtml(condition)}</span></div><div class="coupon-content"><div><h3>${UI.escapeHtml(coupon.name)}</h3><p>${UI.escapeHtml(receivePeriod)}</p><p>${UI.escapeHtml(usePeriod)}</p><p>状态：${UI.escapeHtml(state.statusText)}</p></div><div class="coupon-bottom"><span class="coupon-limit">${UI.escapeHtml(stockText)}</span><button class="button ${disabled ? "button-light" : "button-primary"} button-sm" data-coupon-id="${UI.escapeHtml(coupon.couponId)}" ${disabled ? "disabled" : ""}>${disabled && !state.disabled ? "暂不可领" : state.label}</button></div></div></article>`;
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

  function bindReceive() {
    container.querySelectorAll("[data-coupon-id]:not(:disabled)").forEach((button) => {
      button.addEventListener("click", async () => {
        if (!UI.requireLogin("coupons")) return;
        const couponId = button.dataset.couponId;
        const key = pendingKey(couponId);
        const pending = sessionStorage.getItem(key);
        const requestId = pending || newRequestId();
        sessionStorage.setItem(key, requestId);
        button.disabled = true;
        button.textContent = "领取中……";
        try {
          let result = pending ? await Api.coupon.claimStatus(couponId, requestId) : null;
          if (!result || result.status === "NOT_FOUND") {
            result = await Api.coupon.receive(couponId, requestId);
          }
          for (const delay of [500, 1000, 2000]) {
            if (result.status !== "PROCESSING") break;
            await new Promise(resolve => setTimeout(resolve, delay));
            result = await Api.coupon.claimStatus(couponId, requestId);
          }
          if (result.status === "RECEIVED" || result.status === "REJECTED") {
            sessionStorage.removeItem(key);
            UI.toast(result.message || "优惠券领取成功");
            loadCoupons();
            return;
          }
          UI.toast(result.message || "领取处理中，请稍后查询");
        } catch (error) {
          UI.toast(error.message);
        }
        button.disabled = false;
        button.textContent = "查询领取结果";
      });
    });
  }

  async function loadCoupons() {
    UI.loading(container, "正在加载优惠券");
    try {
      // GET /api/coupon/list -> #coupon-list
      const data = await Api.coupon.list();
      const coupons = couponArray(data);
      if (!coupons) throw new Error("优惠券接口未返回有效的 data 数组");
      if (coupons.length === 0) {
        container.innerHTML = `<div class="empty-state"><span class="empty-icon">${UI.icon("ticket")}</span><h2>暂无可展示的优惠券</h2><p>后端当前没有返回优惠券数据。</p></div>`;
        return;
      }
      container.innerHTML = coupons.map(card).join("");
      bindReceive();
    } catch (error) {
      UI.error(container, error, loadCoupons);
    }
  }

  loadCoupons();
});
