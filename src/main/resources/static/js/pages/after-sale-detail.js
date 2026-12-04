document.addEventListener("DOMContentLoaded", () => {
  if (!UI.requireLogin(`after-sale-detail?afterSaleId=${UI.query("afterSaleId") || ""}`)) return;
  const container = document.getElementById("after-sale-detail");
  const afterSaleId = UI.query("afterSaleId") || "AS202609030001";

  function render(item) {
    const order = item.order;
    const product = order.product;
    const steps = [
      ["提交申请", "系统已收到退货退款申请", item.createdAt, "done"],
      ["资格审核通过", "订单与售后规则校验完成", "2026-09-03 08:42:13", "done"],
      ["等待寄回商品", "请在 7 天内填写退货物流", "进行中", "current"],
      ["商家确认收货", "收货检查后进入退款环节", "待处理", ""],
      ["退款完成", "原路退回支付账户", "待处理", ""],
    ];
    container.innerHTML = `<div class="page-heading"><div><span class="eyebrow">售后详情</span><h1>${item.id}</h1><p>状态更新会同步到订单、支付、库存与优惠券服务。</p></div></div><div class="after-sale-banner"><div><strong>${UI.escapeHtml(product.name)} · ${UI.escapeHtml(item.type)}</strong><span>订单号 ${order.id} · 退款金额 ¥${UI.money(item.amount)}</span></div><span class="after-sale-status">等待寄回商品</span></div><div class="order-detail-grid"><div class="panel"><div class="panel-head"><h2>处理进度</h2><span class="muted">最后更新：刚刚</span></div><div class="panel-body"><ol class="timeline">${steps.map(([title, description, time, state]) => `<li class="timeline-item ${state}"><div><strong>${title}</strong><span>${description}</span></div><time>${time}</time></li>`).join("")}</ol></div></div><aside><div class="panel"><div class="panel-head"><h3>售后信息</h3></div><div class="panel-body"><dl class="info-list"><div class="info-row"><dt>申请类型</dt><dd>${UI.escapeHtml(item.type)}</dd></div><div class="info-row"><dt>申请原因</dt><dd>${UI.escapeHtml(item.reason)}</dd></div><div class="info-row"><dt>退款金额</dt><dd>¥${UI.money(item.amount)}</dd></div><div class="info-row"><dt>退款方式</dt><dd>原路退回</dd></div></dl><div class="side-actions"><a class="button button-dark button-wide" href="customer-service?orderId=${order.id}">联系 AI 客服</a><a class="button button-light button-wide" href="order-detail?orderId=${order.id}">返回订单详情</a></div></div></div></aside></div>`;
  }

  async function loadAfterSale() {
    UI.loading(container, "正在加载售后进度");
    try {
      // GET /api/after-sales/{afterSaleId} -> #after-sale-detail
      render(await Api.afterSale.detail(afterSaleId));
    } catch (error) {
      UI.error(container, error, loadAfterSale);
    }
  }
  loadAfterSale();
});
