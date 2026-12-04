document.addEventListener("DOMContentLoaded", () => {
  const list = document.getElementById("seckill-list");
  const count = document.getElementById("product-count");
  const activityTabs = document.getElementById("activity-tabs");
  const couponId = UI.query("couponId");
  const userCouponId = UI.query("userCouponId");
  const requestedActivityId = UI.query("activityId");
  let activities = [];
  let activeActivityId = null;
  let countdownTimer;

  function firstValue(source, ...keys) {
    if (!source || typeof source !== "object") return undefined;
    for (const key of keys) {
      if (source[key] !== undefined && source[key] !== null) return source[key];
    }
    return undefined;
  }

  function numberValue(value, fallback = 0) {
    const parsed = Number(value);
    return Number.isFinite(parsed) ? parsed : fallback;
  }

  function identifierValue(value, fieldName, required = false) {
    if (value === undefined || value === null || value === "") {
      if (required) throw new Error(`秒杀接口返回数据缺少 ${fieldName}`);
      return null;
    }
    if (typeof value === "number" && !Number.isSafeInteger(value)) {
      throw new Error(`${fieldName} 超出 JavaScript 安全整数范围，请后端将该字段按字符串返回`);
    }
    return String(value);
  }

  function normalizeProduct(source, activity = {}) {
    source = source && typeof source === "object" ? source : {};
    const product = source.product && typeof source.product === "object" ? source.product : {};
    const readProduct = (...keys) => firstValue(source, ...keys) ?? firstValue(product, ...keys);
    const readActivity = (...keys) => firstValue(source, ...keys) ?? firstValue(activity, ...keys);
    const seckillProductId = identifierValue(
      readProduct("seckillProductId", "seckill_product_id"),
      "seckillProductId",
      true,
    );
    const productId = identifierValue(
      readProduct("productId", "product_id") ?? firstValue(product, "id"),
      "productId",
    ) ?? seckillProductId;
    const imageClass = String(readProduct("imageClass", "image_class") || "phone");

    return {
      seckillProductId,
      productId,
      productName: readProduct("productName", "product_name", "name", "title") || `秒杀商品 ${productId ?? ""}`.trim(),
      subtitle: readProduct("subtitle", "description") || `商品编号：${productId ?? "未提供"}`,
      seckillPrice: numberValue(readProduct("seckillPrice", "seckill_price", "price")),
      originalPrice: numberValue(readProduct("originalPrice", "original_price"), null),
      seckillStock: numberValue(readProduct("seckillStock", "seckill_stock", "stock")),
      limitPerUser: numberValue(readProduct("limitPerUser", "limit_per_user"), 1),
      imageUrl: readProduct("imageUrl", "image_url") || "/img/electronics-hero.webp",
      imageClass: ["phone", "headphone", "keyboard"].includes(imageClass) ? imageClass : "phone",
      activityId: readActivity("activityId", "activity_id") ?? "current",
      activityName: readActivity("activityName", "activity_name") || "当前秒杀活动",
      startTime: readActivity("startTime", "start_time"),
      endTime: readActivity("endTime", "end_time"),
      activityStatus: readActivity("activityStatus", "activity_status", "status"),
    };
  }

  function normalizeProducts(result) {
    const payload = result?.data ?? result;
    let rows;
    if (Array.isArray(payload)) rows = payload;
    else if (Array.isArray(payload?.activities)) rows = payload.activities;
    else if (Array.isArray(payload?.records)) rows = payload.records;
    else if (Array.isArray(payload?.list)) rows = payload.list;
    else return null;

    const products = [];
    rows.forEach((row) => {
      const nestedProducts = firstValue(row, "products", "seckillProducts", "seckill_products");
      if (Array.isArray(nestedProducts)) {
        nestedProducts.forEach((product) => products.push(normalizeProduct(product, row)));
      } else {
        products.push(normalizeProduct(row));
      }
    });
    return products
      .map((product, index) => ({ product, index }))
      .sort((left, right) => {
        const leftStart = toTimestamp(left.product.startTime) ?? Number.MAX_SAFE_INTEGER;
        const rightStart = toTimestamp(right.product.startTime) ?? Number.MAX_SAFE_INTEGER;
        return leftStart - rightStart || left.index - right.index;
      })
      .map(({ product }) => product);
  }

  function groupProductsByActivity(products) {
    const groups = new Map();

    products.forEach((product, index) => {
      const activityId = String(product.activityId ?? "current");
      if (!groups.has(activityId)) {
        groups.set(activityId, {
          activityId,
          activityName: product.activityName,
          startTime: product.startTime,
          endTime: product.endTime,
          firstIndex: index,
          products: [],
        });
      }
      groups.get(activityId).products.push(product);
    });

    return Array.from(groups.values()).sort((left, right) => {
      const leftStart = toTimestamp(left.startTime) ?? Number.MAX_SAFE_INTEGER;
      const rightStart = toTimestamp(right.startTime) ?? Number.MAX_SAFE_INTEGER;
      return leftStart - rightStart || left.firstIndex - right.firstIndex;
    });
  }

  function toTimestamp(value) {
    if (!value) return null;
    const timestamp = Date.parse(String(value).replace(" ", "T"));
    return Number.isNaN(timestamp) ? null : timestamp;
  }

  function formatDateTime(value) {
    if (!value) return "时间以活动规则为准";
    return String(value).replace("T", " ").replace(/\.\d+$/, "").slice(0, 16);
  }

  function activityState(product) {
    const now = Date.now();
    const startTime = toTimestamp(product.startTime);
    const endTime = toTimestamp(product.endTime);
    const status = String(product.activityStatus ?? "").toUpperCase();

    if (["2", "ENDED"].includes(status) || (endTime !== null && now >= endTime)) {
      return { available: false, label: "已结束" };
    }
    if (["3", "CANCELLED", "OFF_SHELF", "DISABLED"].includes(status)) {
      return { available: false, label: "已取消" };
    }
    if (startTime !== null && now < startTime) {
      return { available: false, label: "未开始" };
    }
    if (product.seckillStock <= 0) {
      return { available: false, label: "已售罄" };
    }
    return { available: true, label: "抢购中" };
  }

  function countdownText(value) {
    const endTime = toTimestamp(value);
    if (endTime === null) return "正在进行";
    const remaining = endTime - Date.now();
    if (remaining <= 0) return "已结束";

    const totalSeconds = Math.floor(remaining / 1000);
    const days = Math.floor(totalSeconds / 86400);
    const hours = Math.floor((totalSeconds % 86400) / 3600);
    const minutes = Math.floor((totalSeconds % 3600) / 60);
    const seconds = totalSeconds % 60;
    const clock = [hours, minutes, seconds].map((part) => String(part).padStart(2, "0")).join(":");
    return days > 0 ? `距结束 ${days}天 ${clock}` : `距结束 ${clock}`;
  }

  function productCard(product) {
    const state = activityState(product);
    const detailParams = new URLSearchParams({ id: product.seckillProductId });
    if (couponId) detailParams.set("couponId", couponId);
    if (userCouponId) detailParams.set("userCouponId", userCouponId);
    const detailUrl = `/page/user/seckill-detail?${detailParams}`;
    const serviceUrl = `/page/user/customer-service?productId=${encodeURIComponent(String(product.productId ?? ""))}`;
    const originalPrice = product.originalPrice !== null && product.originalPrice > product.seckillPrice
      ? `<span class="original-price">¥${UI.money(product.originalPrice)}</span>`
      : "";
    const action = state.available
      ? `<a class="button button-primary button-sm" href="${UI.escapeHtml(detailUrl)}">立即抢购 ${UI.icon("arrow")}</a>`
      : `<button class="button button-light button-sm" type="button" disabled>${UI.escapeHtml(state.label)}</button>`;

    return `<article class="product-card">
      <a href="${UI.escapeHtml(detailUrl)}" aria-label="查看 ${UI.escapeHtml(product.productName)} 详情">
        <div class="product-image-wrap ${product.imageClass}"><img src="${UI.escapeHtml(product.imageUrl)}" alt="${UI.escapeHtml(product.productName)}" /><span class="card-badge">${UI.escapeHtml(state.label)}</span></div>
      </a>
      <div class="product-body">
        <span class="product-meta">${UI.escapeHtml(product.activityName)} · ${UI.escapeHtml(formatDateTime(product.endTime))}</span>
        <h3 class="product-name"><a href="${UI.escapeHtml(detailUrl)}">${UI.escapeHtml(product.productName)}</a></h3>
        <div class="price-row"><span class="price"><small>¥</small>${UI.money(product.seckillPrice)}</span>${originalPrice}</div>
        <div class="stock-row"><span>剩余 ${UI.money(product.seckillStock)} 件</span><span>每人限购 ${UI.money(product.limitPerUser)} 件</span></div>
        <div class="stock-row"><span data-countdown-end="${UI.escapeHtml(product.endTime)}">${UI.escapeHtml(countdownText(product.endTime))}</span><span>活动 ${UI.escapeHtml(product.activityId)}</span></div>
        <div class="card-actions">${action}<a class="button button-light button-sm" href="${UI.escapeHtml(serviceUrl)}" aria-label="咨询商品">${UI.icon("headset")}</a></div>
      </div>
    </article>`;
  }

  function activityButton(activity) {
    const active = activity.activityId === activeActivityId;
    const activityLabel = `${activity.activityName}，${activity.products.length} 件商品，${formatDateTime(activity.startTime)} 开始`;

    return `<button class="tab-button${active ? " active" : ""}" type="button"
      role="tab" aria-selected="${active}" aria-controls="seckill-list"
      data-activity-id="${UI.escapeHtml(activity.activityId)}"
      title="${UI.escapeHtml(activityLabel)}">
      ${UI.escapeHtml(activity.activityName)}（${activity.products.length}）
    </button>`;
  }

  function renderActiveActivity() {
    const activity = activities.find((item) => item.activityId === activeActivityId) || activities[0];
    if (!activity) return;

    activeActivityId = activity.activityId;
    activityTabs.querySelectorAll("[data-activity-id]").forEach((button) => {
      const active = button.dataset.activityId === activeActivityId;
      button.classList.toggle("active", active);
      button.setAttribute("aria-selected", String(active));
    });

    const totalProducts = activities.reduce((total, item) => total + item.products.length, 0);
    count.textContent = `${activities.length} 个活动 · 共 ${totalProducts} 件商品 · 当前显示 ${activity.products.length} 件`;
    list.innerHTML = activity.products.map(productCard).join("");
    startCountdown();
  }

  function renderActivities() {
    activityTabs.hidden = activities.length === 0;
    activityTabs.innerHTML = activities.map(activityButton).join("");
    renderActiveActivity();
  }

  function startCountdown() {
    clearInterval(countdownTimer);
    const update = () => {
      list.querySelectorAll("[data-countdown-end]").forEach((element) => {
        element.textContent = countdownText(element.dataset.countdownEnd);
      });
    };
    update();
    if (list.querySelector("[data-countdown-end]")) countdownTimer = setInterval(update, 1000);
  }

  async function loadProducts() {
    UI.loading(list, "正在加载秒杀商品");
    try {
      // GET /api/seckill/list：一次返回全部进行中的商品；前端按 activityId 分组。
      const data = await Api.seckill.list({ couponId, userCouponId });
      const products = normalizeProducts(data);
      if (!products) throw new Error("秒杀接口未返回有效的 data 数组");
      activities = groupProductsByActivity(products);

      if (!activities.length) {
        activeActivityId = null;
        activityTabs.hidden = true;
        activityTabs.innerHTML = "";
        count.textContent = "0 个进行中活动";
        list.innerHTML = '<div class="empty-state"><h2>当前没有进行中的秒杀</h2><p>新的秒杀活动开始后会显示在这里。</p></div>';
        clearInterval(countdownTimer);
        return;
      }

      const requestedActivity = requestedActivityId === null
        ? null
        : activities.find((activity) => activity.activityId === String(requestedActivityId));
      activeActivityId = requestedActivity?.activityId || activities[0].activityId;
      renderActivities();
    } catch (error) {
      activities = [];
      activeActivityId = null;
      activityTabs.hidden = true;
      activityTabs.innerHTML = "";
      count.textContent = "";
      UI.error(list, error, loadProducts);
    }
  }

  activityTabs.addEventListener("click", (event) => {
    const button = event.target.closest("[data-activity-id]");
    if (!button || !activityTabs.contains(button)) return;
    activeActivityId = button.dataset.activityId;
    renderActiveActivity();
  });

  if (couponId) UI.toast("已携带优惠券信息，能否使用以下单时服务端校验为准");
  loadProducts();
});
