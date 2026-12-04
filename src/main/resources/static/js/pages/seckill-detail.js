document.addEventListener("DOMContentLoaded", () => {
  const container = document.getElementById("product-detail");
  const rawSeckillProductId = UI.query("id");
  const userCouponId = UI.query("userCouponId");
  let product;

  function firstValue(source, ...keys) {
    if (!source || typeof source !== "object") return undefined;
    for (const key of keys) {
      if (source[key] !== undefined && source[key] !== null) return source[key];
    }
    return undefined;
  }

  function identifierValue(value, fieldName, required = false) {
    if (value === undefined || value === null || value === "") {
      if (required) throw new Error(`缺少 ${fieldName}`);
      return null;
    }
    if (typeof value === "number" && !Number.isSafeInteger(value)) {
      throw new Error(`${fieldName} 超出 JavaScript 安全整数范围，请后端将该字段按字符串返回`);
    }
    return String(value);
  }

  function numberValue(value, fallback = 0) {
    const parsed = Number(value);
    return Number.isFinite(parsed) ? parsed : fallback;
  }

  function normalizeDetail(result, requestedId) {
    const source = result && typeof result === "object" ? result : {};
    const seckillProduct = firstValue(source, "seckillProduct", "seckill_product") || source;
    const baseProduct = firstValue(source, "product", "productInfo", "product_info") || {};
    const activity = firstValue(source, "activity", "seckillActivity", "seckill_activity") || {};
    const readSeckill = (...keys) => firstValue(seckillProduct, ...keys) ?? firstValue(source, ...keys);
    const readProduct = (...keys) => firstValue(source, ...keys) ?? firstValue(baseProduct, ...keys);
    const readActivity = (...keys) => firstValue(source, ...keys) ?? firstValue(activity, ...keys);
    const responseId = identifierValue(readSeckill("seckillProductId", "seckill_product_id"), "seckillProductId");
    const seckillProductId = responseId || requestedId;

    if (responseId && responseId !== requestedId) {
      throw new Error("秒杀商品详情与当前 seckillProductId 不一致");
    }

    const activityId = identifierValue(readActivity("activityId", "activity_id"), "activityId");
    const productId = identifierValue(readSeckill("productId", "product_id") ?? firstValue(baseProduct, "id"), "productId");
    const imageClass = String(readProduct("imageClass", "image_class") || "phone");

    return {
      seckillProductId,
      activityId,
      productId,
      productName: readProduct("productName", "product_name", "name", "title") || `秒杀商品 ${productId || ""}`.trim(),
      description: readProduct("subtitle", "description") || "请确认秒杀商品和支付金额后提交付款。",
      seckillPrice: numberValue(readSeckill("seckillPrice", "seckill_price", "price")),
      originalPrice: numberValue(readProduct("originalPrice", "original_price"), null),
      seckillStock: numberValue(readSeckill("seckillStock", "seckill_stock", "stock")),
      limitPerUser: numberValue(readSeckill("limitPerUser", "limit_per_user"), 1),
      activityName: readActivity("activityName", "activity_name") || "当前秒杀活动",
      startTime: readActivity("startTime", "start_time"),
      endTime: readActivity("endTime", "end_time"),
      imageUrl: readProduct("imageUrl", "image_url") || "/img/electronics-hero.webp",
      imageClass: ["phone", "headphone", "keyboard"].includes(imageClass) ? imageClass : "phone",
      brand: readProduct("brand") || "未提供",
      sales: numberValue(readProduct("sales"), null),
    };
  }

  function formatDateTime(value) {
    if (!value) return "以活动规则为准";
    return String(value).replace("T", " ").replace(/\.\d+$/, "").slice(0, 16);
  }

  function submitPaymentForm(html) {
    const wrapper = document.createElement("div");
    wrapper.hidden = true;
    wrapper.innerHTML = html;
    const form = wrapper.querySelector("form");
    if (!form) throw new Error("付款接口返回的支付表单无效");
    document.body.appendChild(wrapper);
    form.submit();
  }

  function openPaymentResult(result) {
    const html = typeof result === "string" && /^\s*</.test(result)
      ? result
      : firstValue(result, "formHtml", "payForm", "html");
    if (html) {
      submitPaymentForm(String(html));
      return;
    }

    const payUrl = typeof result === "string"
      ? result
      : firstValue(result, "payUrl", "paymentUrl", "url");
    if (!payUrl) throw new Error("付款接口未返回 payUrl 或支付表单");

    const target = new URL(String(payUrl), location.origin);
    if (!["http:", "https:"].includes(target.protocol)) throw new Error("付款地址无效");
    location.href = target.href;
  }

  function render(data) {
    const originalPrice = data.originalPrice !== null && data.originalPrice > data.seckillPrice
      ? `<span class="original-price">¥${UI.money(data.originalPrice)}</span>`
      : "";
    const disabled = data.seckillStock <= 0;
    const productIdText = data.productId || "未提供";

    container.innerHTML = `<div class="detail-layout">
      <div class="detail-visual ${data.imageClass}">
        <img src="${UI.escapeHtml(data.imageUrl)}" alt="${UI.escapeHtml(data.productName)}" />
        <a class="back-link" href="/page/user/seckill">${UI.icon("back")} 返回秒杀专区</a>
        <span class="visual-label">秒杀商品下单确认</span>
      </div>
      <div class="detail-panel">
        <span class="eyebrow">${UI.escapeHtml(data.activityName)} · 确认下单</span>
        <h1 class="detail-title">${UI.escapeHtml(data.productName)}</h1>
        <p class="detail-desc">${UI.escapeHtml(data.description)}</p>
        <div class="deal-price">
          <div><span class="product-meta">应付金额</span><div class="price-row"><span class="price"><small>¥</small>${UI.money(data.seckillPrice)}</span>${originalPrice}</div></div>
          <div class="deal-countdown"><span>购买数量</span><strong>1 件</strong></div>
        </div>
        <div class="detail-list">
          <div class="detail-row"><span>秒杀商品ID</span><strong>${UI.escapeHtml(data.seckillProductId)}</strong></div>
          <div class="detail-row"><span>商品编号</span><strong>${UI.escapeHtml(productIdText)}</strong></div>
          <div class="detail-row"><span>活动编号</span><strong>${UI.escapeHtml(data.activityId || "未提供")}</strong></div>
          <div class="detail-row"><span>活动时间</span><strong>${UI.escapeHtml(formatDateTime(data.startTime))} 至 ${UI.escapeHtml(formatDateTime(data.endTime))}</strong></div>
          <div class="detail-row"><span>品牌与销量</span><strong>${UI.escapeHtml(data.brand)} · ${data.sales === null ? "销量未提供" : `已售 ${UI.money(data.sales)} 件`}</strong></div>
          <div class="detail-row"><span>库存与限购</span><strong>剩余 ${UI.money(data.seckillStock)} 件 · 每人限购 ${UI.money(data.limitPerUser)} 件</strong></div>
        </div>
        <div class="detail-actions">
          <button class="button button-primary" id="place-order" type="button" ${disabled ? "disabled" : ""}>${UI.icon("bolt")} ${disabled ? "已售罄" : `立即下单 ¥${UI.money(data.seckillPrice)}`}</button>
          <a class="button button-light" href="/page/user/customer-service?productId=${encodeURIComponent(productIdText)}">${UI.icon("headset")} 咨询客服</a>
        </div>
        <p class="detail-footnote">${UI.icon("shield")} 下单时会再次校验 JWT、活动状态、购买资格和秒杀库存</p>
      </div>
    </div>`;

    document.getElementById("place-order")?.addEventListener("click", async (event) => {
      const returnParams = new URLSearchParams({ id: data.seckillProductId });
      if (userCouponId) returnParams.set("userCouponId", userCouponId);
      if (!UI.requireLogin(`seckill-detail?${returnParams}`)) return;
      const button = event.currentTarget;
      button.disabled = true;
      button.textContent = "正在提交订单……";

      const paymentRequest = {
        seckillProductId: data.seckillProductId,
        quantity: 1,
        payType: "ALIPAY",
      };
      if (userCouponId) paymentRequest.userCouponId = userCouponId;

      try {
        // POST /api/seckill/pay；ApiClient 自动携带 Authorization: Bearer <JWT>。
        const result = await Api.seckill.pay(paymentRequest);
        openPaymentResult(result);
      } catch (error) {
        button.disabled = false;
        button.innerHTML = `${UI.icon("bolt")} 立即下单 ¥${UI.money(data.seckillPrice)}`;
        UI.toast(error.message);
      }
    });
  }

  async function loadDetail() {
    UI.loading(container, "正在加载秒杀商品信息");
    try {
      const seckillProductId = identifierValue(rawSeckillProductId, "seckillProductId", true);
      // GET /api/seckill/sec-checkout?seckillProductId=...；ApiClient 自动携带 JWT。
      const result = await Api.seckill.checkout(seckillProductId);
      product = normalizeDetail(result, seckillProductId);
      render(product);
    } catch (error) {
      UI.error(container, error, loadDetail);
    }
  }

  loadDetail();
});
