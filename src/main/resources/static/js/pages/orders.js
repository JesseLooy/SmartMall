document.addEventListener("DOMContentLoaded", () => {
  if (!UI.requireLogin("orders")) return;

  const container = document.getElementById("order-list");
  const count = document.getElementById("order-count");
  const tabs = document.getElementById("order-tabs");
  let status = "ALL";

  const statusMeta = {
    PENDING: ["待支付", "status-pending"],
    PAID: ["已支付", "status-paid"],
    DONE: ["已完成", "status-done"],
    CANCELLED: ["已取消", "status-cancelled"],
    CLOSED: ["已关闭", "status-cancelled"],
    AFTER_SALE: ["售后处理中", "status-after-sale"],
    REFUNDING: ["退款处理中", "status-after-sale"],
    REFUNDED: ["已退款", "status-done"],
  };

  function text(value, fallback = "—") {
    return value === null || value === undefined || value === ""
      ? fallback
      : String(value);
  }

  function formatDateTime(value) {
    return text(value).replace("T", " ");
  }

  function imageSource(value) {
    const source = text(value, "").trim();
    return /^(https?:\/\/|\/(?!\/))/i.test(source)
      ? source
      : "/img/electronics-hero.webp";
  }

  function bindImageFallbacks(root) {
    root.querySelectorAll?.("img[data-order-image]").forEach((image) => {
      image.addEventListener("error", () => {
        image.src = "/img/electronics-hero.webp";
      }, { once: true });
    });
  }

  function statusPill(value) {
    const statusCode = text(value, "UNKNOWN").toUpperCase();
    const [label, className] = statusMeta[statusCode]
      || [statusCode, "status-cancelled"];
    return `<span class="status ${className}">${UI.escapeHtml(label)}</span>`;
  }

  function normalizeOrder(order) {
    if (!order || typeof order !== "object") {
      throw new Error("订单数据格式不正确");
    }

    const oldProduct = order.product || {};
    // orderId 是 19 位 Long，JSON 数字会丢失精度；orderNo 是字符串且与 orderId 相同。
    const id = text(order.orderNo ?? order.id ?? order.orderId, "");
    const productId = text(order.productId ?? oldProduct.id);
    const seckillProductId = text(
      order.seckillProductId ?? oldProduct.seckillProductId ?? oldProduct.id,
    );

    return {
      id,
      productId,
      seckillProductId,
      productName: text(order.productName ?? oldProduct.name, `商品 ${productId}`),
      brand: text(order.brand ?? oldProduct.brand, ""),
      productDescription: text(
        order.productDescription ?? oldProduct.description ?? oldProduct.subtitle,
        "暂无商品描述",
      ),
      imageUrl: imageSource(order.imageUrl ?? oldProduct.imageUrl),
      imageClass: ["phone", "headphone", "keyboard"].includes(oldProduct.imageClass)
        ? oldProduct.imageClass
        : "",
      status: text(order.status, "UNKNOWN").toUpperCase(),
      createdAt: formatDateTime(order.createTime ?? order.createdAt),
      quantity: order.quantity ?? 0,
      originalPrice: order.originalPrice ?? oldProduct.originalPrice ?? 0,
      seckillPrice: order.seckillPrice ?? oldProduct.price ?? 0,
      payAmount: order.payAmount ?? order.amount ?? 0,
    };
  }

  function extractOrders(payload) {
    const data = payload && typeof payload === "object" && !Array.isArray(payload)
      && payload.data !== undefined
      ? payload.data
      : payload;

    if (Array.isArray(data)) return data;
    if (Array.isArray(data?.records)) return data.records;
    if (Array.isArray(data?.list)) return data.list;
    throw new Error("订单列表返回格式不正确：没有找到订单数组");
  }

  function card(rawOrder) {
    const order = normalizeOrder(rawOrder);
    const safeId = UI.escapeHtml(order.id || "未知订单");
    const encodedId = encodeURIComponent(order.id);
    const disabledStatus = ["CANCELLED", "CLOSED"].includes(order.status);

    return `<article class="order-card">
      <div class="order-head">
        <span>订单号：<strong>${safeId}</strong></span>
        <span>${UI.escapeHtml(order.createdAt)}</span>
      </div>
      <div class="order-body">
        <div class="order-product">
          <div class="order-thumb ${order.imageClass}">
            <img data-order-image src="${UI.escapeHtml(order.imageUrl)}" alt="${UI.escapeHtml(order.productName)}" />
          </div>
          <div>
            <h3>${UI.escapeHtml(order.productName)}</h3>
            <p>${order.brand ? `${UI.escapeHtml(order.brand)} · ` : ""}${UI.escapeHtml(order.productDescription)}</p>
            <p>商品 ID：${UI.escapeHtml(order.productId)} · 秒杀商品 ID：${UI.escapeHtml(order.seckillProductId)} · 数量 × ${UI.escapeHtml(order.quantity)}</p>
            <p>${statusPill(order.status)}</p>
          </div>
        </div>
        <div class="order-side">
          <div class="order-total">实付 ¥${UI.money(order.payAmount)}</div>
          <div class="muted">秒杀价 ¥${UI.money(order.seckillPrice)} · 原价 ¥${UI.money(order.originalPrice)}</div>
          <div class="order-actions">
            <a class="button button-light button-sm" href="order-detail?orderId=${encodedId}">订单详情</a>
            ${!disabledStatus ? `<a class="button button-dark button-sm" href="customer-service?orderId=${encodedId}">${UI.icon("bot")} AI 售后</a>` : ""}
          </div>
        </div>
      </div>
    </article>`;
  }

  async function loadOrders() {
    UI.loading(container, "正在加载订单");
    try {
      // ApiClient 已自动解包 { code, message, data }，这里接收到的是 data。
      const orders = extractOrders(await Api.order.list(status));
      count.textContent = `共 ${orders.length} 笔订单`;
      container.innerHTML = orders.length
        ? orders.map(card).join("")
        : '<div class="empty-state"><h2>暂无相关订单</h2><p>换一个状态筛选，或去秒杀专区看看。</p><a class="button button-primary" href="seckill">去秒杀</a></div>';
      bindImageFallbacks(container);
    } catch (error) {
      UI.error(container, error, loadOrders);
    }
  }

  tabs.addEventListener("click", (event) => {
    const button = event.target.closest("[data-status]");
    if (!button) return;
    tabs.querySelectorAll(".tab-button")
      .forEach((item) => item.classList.remove("active"));
    button.classList.add("active");
    status = button.dataset.status;
    loadOrders();
  });

  loadOrders();
});
