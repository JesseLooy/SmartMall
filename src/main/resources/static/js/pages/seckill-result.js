document.addEventListener("DOMContentLoaded", () => {
  const container = document.getElementById("seckill-result");
  const requestId = UI.query("requestId");
  let attempts = 0;

  function renderProcessing() {
    container.innerHTML = `<div class="result-card"><span class="result-icon pending">${UI.icon("refresh")}</span><h1>抢购请求已受理</h1><p>库存正在锁定，RocketMQ 异步生成订单中。</p><div class="request-box"><span>请求编号</span><strong>${UI.escapeHtml(requestId || "暂无")}</strong></div><div class="loading-dots"><i></i><i></i><i></i></div></div>`;
  }

  async function poll() {
    if (!requestId) {
      container.innerHTML = '<div class="result-card"><h1>缺少请求编号</h1><p>请从商品详情重新发起秒杀。</p><a class="button button-primary" href="seckill">返回秒杀专区</a></div>';
      return;
    }
    renderProcessing();
    try {
      // GET /api/order/seckill-result/{requestId} -> #seckill-result
      const result = await Api.seckill.result(requestId);
      if (result.status === "PROCESSING" && attempts++ < 10) {
        setTimeout(poll, 1000);
        return;
      }
      if (result.status === "SUCCESS") {
        container.innerHTML = `<div class="result-card"><span class="result-icon">${UI.icon("check")}</span><h1>订单创建成功</h1><p>请在 15 分钟内完成支付。</p><div class="request-box"><span>订单号</span><strong>${result.orderId}</strong></div><div class="result-actions"><a class="button button-primary" href="order-detail?orderId=${result.orderId}">查看并支付</a><a class="button button-light" href="seckill">继续抢购</a></div></div>`;
      } else {
        throw new Error("未查询到有效的抢购结果");
      }
    } catch (error) {
      UI.error(container, error, poll);
    }
  }

  poll();
});
