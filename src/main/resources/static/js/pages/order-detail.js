document.addEventListener("DOMContentLoaded", () => {
  const requestedOrderId = UI.query("orderId") || "";
  if (!UI.requireLogin(`order-detail?orderId=${encodeURIComponent(requestedOrderId)}`)) return;

  const container = document.getElementById("order-detail");
  const statusMeta = {
    PENDING: ["待支付", "status-pending"],
    PAID: ["已支付", "status-paid"],
    DONE: ["已完成", "status-done"],
    CANCELED: ["已取消", "status-cancelled"],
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
    if (!order || typeof order !== "object" || Array.isArray(order)) {
      throw new Error("订单详情返回格式不正确");
    }

    const oldProduct = order.product || {};
    const id = text(order.orderId ?? order.id ?? order.orderNo, "");
    const productId = text(order.productId ?? oldProduct.id);
    const seckillProductId = text(
      order.seckillProductId ?? oldProduct.seckillProductId ?? oldProduct.id,
    );

    return {
      id,
      orderId: id,
      orderNo: text(order.orderNo ?? order.id ?? order.orderId),
      productId,
      seckillProductId,
      productName: text(order.productName ?? oldProduct.name, `商品 ${productId}`),
      brand: text(order.brand ?? oldProduct.brand, "—"),
      productDescription: text(
        order.productDescription ?? oldProduct.description ?? oldProduct.subtitle,
        "暂无商品描述",
      ),
      originalPrice: order.originalPrice ?? oldProduct.originalPrice ?? 0,
      imageUrl: imageSource(order.imageUrl ?? oldProduct.imageUrl),
      imageClass: ["phone", "headphone", "keyboard"].includes(oldProduct.imageClass)
        ? oldProduct.imageClass
        : "",
      status: text(order.status, "UNKNOWN").toUpperCase(),
      quantity: order.quantity ?? 0,
      seckillPrice: order.seckillPrice ?? oldProduct.price ?? 0,
      totalAmount: order.totalAmount ?? ((order.amount ?? 0) + (order.discount ?? 0)),
      discountAmount: order.discountAmount ?? order.discount ?? 0,
      payAmount: order.payAmount ?? order.amount ?? 0,
      payType: text(order.payType),
      alipayTradeNo: text(order.alipayTradeNo),
      userId: text(order.userId),
      userCouponId: text(order.userCouponId),
      createTime: formatDateTime(order.createTime ?? order.createdAt),
      payTime: formatDateTime(order.payTime ?? order.paidAt),
      expireTime: formatDateTime(order.expireTime),
      updateTime: formatDateTime(order.updateTime),
    };
  }

  function extractOrder(payload) {
    const data = payload && typeof payload === "object" && !Array.isArray(payload)
      && payload.data !== undefined
      ? payload.data
      : payload;

    const rows = Array.isArray(data)
      ? data
      : Array.isArray(data?.records)
        ? data.records
        : Array.isArray(data?.list)
          ? data.list
          : null;

    if (!rows) return data;
    return rows.find((item) => {
      const candidate = text(item?.orderNo ?? item?.id ?? item?.orderId, "");
      return candidate === requestedOrderId;
    }) || (rows.length === 1 ? rows[0] : null);
  }

  function paymentName(payType, status) {
    if (status === "PENDING") return "尚未支付";
    if (payType === "ALIPAY") return "支付宝";
    return payType;
  }

  function infoRow(label, value) {
    return `<div class="info-row"><dt>${UI.escapeHtml(label)}</dt><dd>${UI.escapeHtml(value)}</dd></div>`;
  }

  function render(rawOrder) {
    if (!rawOrder) throw new Error("订单不存在");
    const order = normalizeOrder(rawOrder);
    if (!order.id) throw new Error("订单数据缺少 orderNo/orderId");

    const safeId = UI.escapeHtml(order.id);
    const encodedId = encodeURIComponent(order.id);
    const encodedSeckillProductId = encodeURIComponent(order.seckillProductId);
    const canPay = order.status === "PENDING";
    const canAskService = !["CANCELED", "CANCELLED", "CLOSED"].includes(order.status);
    const productLink = order.seckillProductId !== "—"
      ? `<a class="text-link" href="seckill-detail?id=${encodedSeckillProductId}">查看商品 →</a>`
      : "";

    container.innerHTML = `<div class="page-heading">
      <div>
        <span class="eyebrow">订单详情</span>
        <h1>${safeId}</h1>
        <p>创建于 ${UI.escapeHtml(order.createTime)}</p>
      </div>
      ${statusPill(order.status)}
    </div>
    <div class="order-detail-grid">
      <div class="panel">
        <div class="panel-head"><h2>商品与订单信息</h2>${productLink}</div>
        <div class="panel-body">
          <div class="order-product">
            <div class="order-thumb ${order.imageClass}">
              <img data-order-image src="${UI.escapeHtml(order.imageUrl)}" alt="${UI.escapeHtml(order.productName)}" />
            </div>
            <div>
              <h3>${UI.escapeHtml(order.productName)}</h3>
              <p>品牌：${UI.escapeHtml(order.brand)}</p>
              <p>${UI.escapeHtml(order.productDescription)}</p>
              <p>数量 × ${UI.escapeHtml(order.quantity)} · 秒杀单价 ¥${UI.money(order.seckillPrice)}</p>
            </div>
          </div>
          <dl class="info-list" style="margin-top:20px">
            ${infoRow("订单状态", statusMeta[order.status]?.[0] || order.status)}
            ${infoRow("订单 ID", order.orderId)}
            ${infoRow("订单编号", order.orderNo)}
            ${infoRow("用户 ID", order.userId)}
            ${infoRow("商品 ID", order.productId)}
            ${infoRow("秒杀商品 ID", order.seckillProductId)}
            ${infoRow("优惠券记录 ID", order.userCouponId)}
            ${infoRow("支付方式", paymentName(order.payType, order.status))}
            ${infoRow("支付宝交易号", order.alipayTradeNo)}
            ${infoRow("支付时间", order.payTime)}
            ${infoRow("订单过期时间", order.expireTime)}
            ${infoRow("创建时间", order.createTime)}
            ${infoRow("最后更新时间", order.updateTime)}
          </dl>
        </div>
      </div>
      <aside>
        <div class="panel">
          <div class="panel-head"><h3>金额明细</h3></div>
          <div class="panel-body">
            <div class="price-breakdown">
              <div class="price-line"><span>商品原价（单件）</span><strong>¥${UI.money(order.originalPrice)}</strong></div>
              <div class="price-line"><span>秒杀价（单件）</span><strong>¥${UI.money(order.seckillPrice)}</strong></div>
              <div class="price-line"><span>商品总额</span><strong>¥${UI.money(order.totalAmount)}</strong></div>
              <div class="price-line discount"><span>优惠金额</span><strong>-¥${UI.money(order.discountAmount)}</strong></div>
              <div class="price-line"><span>运费</span><strong>¥0</strong></div>
              <div class="price-line total"><span>实付金额</span><strong>¥${UI.money(order.payAmount)}</strong></div>
            </div>
            <div class="side-actions">
              ${canPay ? '<button class="button button-primary button-wide" id="pay-order">立即支付</button><button class="button button-light button-wide" id="cancel-order">取消订单</button>' : ""}
              ${canAskService ? `<a class="button button-dark button-wide" href="customer-service?orderId=${encodedId}">咨询 AI 售后</a>` : ""}
              <a class="button button-light button-wide" href="orders">返回订单列表</a>
            </div>
          </div>
        </div>
      </aside>
    </div>`;

    bindImageFallbacks(container);

    document.getElementById("pay-order")?.addEventListener("click", async (event) => {
      const button = event.currentTarget;
      button.disabled = true;
      try {
        const result = await Api.order.pay(order.id);
        if (result?.status === "PAID") {
          loadOrder();
          return;
        }
        const template = document.createElement("template");
        template.innerHTML = typeof result === "string" ? result : "";
        const form = template.content.querySelector("form[action]");
        if (!form || !["http:", "https:"].includes(new URL(form.action, location.origin).protocol)) {
          throw new Error("付款接口返回的支付表单无效");
        }
        form.hidden = true;
        document.body.appendChild(form);
        HTMLFormElement.prototype.submit.call(form);
      } catch (error) {
        button.disabled = false;
        UI.toast(error.message);
      }
    });

    document.getElementById("cancel-order")?.addEventListener("click", async (event) => {
      if (!confirm("确定取消订单并释放秒杀库存吗？")) return;
      const button = event.currentTarget;
      button.disabled = true;
      try {
        const result = await Api.order.cancel(order.id);
        if (["CANCELED", "CANCELLED"].includes(result.status)) {
          UI.toast("订单已取消");
        } else if (result.status === "PAID") {
          UI.toast("订单已支付");
        } else {
          UI.toast("支付宝交易状态待确认，请稍后查看订单");
        }
        loadOrder();
      } catch (error) {
        button.disabled = false;
        UI.toast(error.message);
      }
    });
  }

  async function loadOrder() {
    if (!requestedOrderId) {
      UI.error(container, new Error("页面地址缺少 orderId 参数"), () => {
        location.href = "orders";
      });
      return;
    }

    UI.loading(container, "正在加载订单详情");
    try {
      // ApiClient 已自动解包 { code, message, data }；兼容 data 为对象或数组。
      render(extractOrder(await Api.order.detail(requestedOrderId)));
    } catch (error) {
      UI.error(container, error, loadOrder);
    }
  }

  loadOrder();
});
