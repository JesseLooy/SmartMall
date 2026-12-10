(() => {
  "use strict";

  const config = window.AppConfig;
  const MOCK_KEY = "flash_mock_api_state_v2";

  const products = [
    { id: "1001", seckillProductId: "2096573630284148736", name: "曜石 Pro 智能手机", subtitle: "旗舰影像 · 256GB · 钛灰", category: "数码手机", price: 3999, originalPrice: 5999, stock: 23, soldPercent: 82, imageClass: "phone", badge: "今日爆款", couponId: "c100", description: "旗舰级影像系统，低功耗芯片与全天候续航。" },
    { id: "1002", seckillProductId: "2096573630284148737", name: "沉浸式降噪耳机", subtitle: "空间音频 · 40 小时续航", category: "影音设备", price: 199, originalPrice: 599, stock: 102, soldPercent: 57, imageClass: "headphone", badge: "直降 400", couponId: "c20", description: "自适应降噪与空间音频，适合通勤和长时间使用。" },
    { id: "1003", seckillProductId: "2096573630284148738", name: "铝合金机械键盘", subtitle: "三模连接 · 热插拔 · 87 键", category: "电脑外设", price: 299, originalPrice: 699, stock: 41, soldPercent: 74, imageClass: "keyboard", badge: "限量 300 件", couponId: "c50", description: "紧凑配列、三模连接和全键热插拔设计。" },
  ];

  const coupons = [
    { id: "c100", value: 100, threshold: 3000, title: "满 3000 减 100", scope: "手机数码品类可用", expiry: "2026-09-10 23:59", remaining: 26, productId: "1001" },
    { id: "c50", value: 50, threshold: 500, title: "满 500 减 50", scope: "全场商品可用", expiry: "2026-09-12 23:59", remaining: 138, productId: "1003" },
    { id: "c20", value: 20, threshold: 199, title: "满 199 减 20", scope: "影音与外设品类可用", expiry: "2026-09-08 23:59", remaining: 64, productId: "1002" },
    { id: "c8", value: 80, threshold: 800, title: "满 800 减 80", scope: "新用户全场券", expiry: "2026-09-06 23:59", remaining: 0, productId: "1001" },
  ];

  const baseOrders = [
    { id: "202609030001", productId: "1001", status: "PENDING", createdAt: "2026-09-03 11:32:21", amount: 3899, discount: 100, couponName: "满 3000 减 100", quantity: 1, payExpire: "00:13:27" },
    { id: "202609020003", productId: "1002", status: "PAID", createdAt: "2026-09-02 20:04:16", amount: 179, discount: 20, couponName: "满 199 减 20", quantity: 1, paidAt: "2026-09-02 20:05:02" },
    { id: "202609010008", productId: "1003", status: "AFTER_SALE", createdAt: "2026-09-01 14:18:43", amount: 299, discount: 0, couponName: "未使用优惠券", quantity: 1, paidAt: "2026-09-01 14:19:30", afterSaleId: "AS202609030001" },
    { id: "202608310016", productId: "1002", status: "CANCELLED", createdAt: "2026-08-31 10:21:09", amount: 199, discount: 0, couponName: "未使用优惠券", quantity: 1 },
  ];

  const initialMockState = {
    claimedCoupons: [],
    usedCoupons: ["c8"],
    orderStatuses: {},
    generatedOrders: [],
    seckillRequests: {},
    afterSales: {
      AS202609030001: { id: "AS202609030001", orderId: "202609010008", type: "退货退款", reason: "商品与预期不符", amount: 299, status: "WAIT_RETURN", createdAt: "2026-09-03 08:42:10" },
    },
  };

  function loadMockState() {
    try {
      return { ...structuredClone(initialMockState), ...JSON.parse(localStorage.getItem(MOCK_KEY) || "{}") };
    } catch (_) {
      return structuredClone(initialMockState);
    }
  }

  function saveMockState(value) {
    localStorage.setItem(MOCK_KEY, JSON.stringify(value));
  }

  function buildQuery(params = {}) {
    const search = new URLSearchParams();
    Object.entries(params).forEach(([key, value]) => {
      if (value !== undefined && value !== null && value !== "" && value !== "ALL") search.set(key, value);
    });
    return search.toString();
  }

  async function request(path, options = {}) {
    const method = options.method || "GET";
    const queryString = buildQuery(options.query);
    const requestPath = `${path}${queryString ? `?${queryString}` : ""}`;

    if (config.MOCK_MODE) {
      await new Promise((resolve) => setTimeout(resolve, options.mockDelay ?? 280));
      return mockRequest(path, { ...options, method });
    }

    const token = localStorage.getItem(config.TOKEN_KEY);
    const headers = {
      Accept: "application/json",
      ...options.headers,
    };

    // 统一 JWT 请求头：除登录/注册外，任何已登录请求都会自动携带。
    if (!options.skipAuth && token) headers.Authorization = `Bearer ${token}`;
    if (options.body !== undefined) headers["Content-Type"] = "application/json";

    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), options.timeoutMs ?? config.TIMEOUT_MS);
    try {
      const response = await fetch(`${config.BASE_URL}${requestPath}`, {
        method,
        headers,
        body: options.body === undefined ? undefined : JSON.stringify(options.body),
        signal: controller.signal,
        credentials: "same-origin",
      });

      if (response.status === 401) {
        localStorage.removeItem(config.TOKEN_KEY);
        localStorage.removeItem(config.USER_KEY);
        const current = location.pathname.split("/").pop() + location.search;
        location.href = `login?redirect=${encodeURIComponent(current)}`;
        throw new Error("登录状态已失效，请重新登录");
      }

      let payload;
      if (options.acceptTextResponse) {
        const text = await response.text();
        try {
          payload = text ? JSON.parse(text) : {};
        } catch (_) {
          payload = text;
        }
      } else {
        payload = await response.json().catch(() => ({}));
      }
      const codeIsInvalid = options.expectedCode !== undefined
        ? payload === null || typeof payload !== "object" || payload.code !== options.expectedCode
        : typeof payload === "object" && payload !== null && payload.code !== undefined && ![0, 200].includes(payload.code);
      if (!response.ok || codeIsInvalid) {
        throw new Error((typeof payload === "object" && payload?.message) || `请求失败（HTTP ${response.status}）`);
      }
      return typeof payload === "object" && payload !== null && payload.data !== undefined ? payload.data : payload;
    } catch (error) {
      if (error.name === "AbortError") throw new Error("请求超时，请稍后重试");
      throw error;
    } finally {
      clearTimeout(timer);
    }
  }

  function allOrders(mockState) {
    return [...mockState.generatedOrders, ...baseOrders].map((order) => ({
      ...order,
      status: mockState.orderStatuses[order.id] || order.status,
      afterSaleId: order.afterSaleId || Object.values(mockState.afterSales).find((item) => item.orderId === order.id)?.id,
    }));
  }

  function orderWithProduct(order, mockState) {
    if (!order) return null;
    return { ...order, status: mockState.orderStatuses[order.id] || order.status, product: products.find((item) => item.id === order.productId) };
  }

  function mockRequest(path, options) {
    const method = options.method;
    const body = options.body || {};
    const query = options.query || {};
    const mockState = loadMockState();
    const ep = config.endpoints;

    if (path === ep.login && method === "POST") {
      return `mock-jwt-${Date.now()}`;
    }
    if (path === ep.register && method === "POST") {
      return { token: `mock-jwt-${Date.now()}`, user: { id: "u10001", username: body.username, email: body.email } };
    }
    if (path === ep.profile) return JSON.parse(localStorage.getItem(config.USER_KEY) || "null");

    if (path === ep.seckillList) {
      return products.filter((item) => !query.category || query.category === "all" || item.category === query.category);
    }
    if (path === ep.seckillCheckout && method === "GET") {
      const seckillProductId = String(query.seckillProductId || "");
      const product = products.find((item) => item.seckillProductId === seckillProductId);
      if (!product) throw new Error("秒杀商品不存在");
      return {
        seckillProductId: product.seckillProductId,
        activityId: "10001",
        seckillPrice: product.price,
        seckillStock: product.stock,
        limitPerUser: 1,
        activityName: "限时秒杀活动",
        startTime: "2026-09-06T13:00:00",
        endTime: "2026-09-06T23:59:59",
        productId: product.id,
        productName: product.name,
        originalPrice: product.originalPrice,
        imageUrl: "/img/electronics-hero.webp",
        description: product.description,
        brand: "闪购精选",
        sales: product.soldPercent,
      };
    }
    if (/^\/api\/seckill\/\d+$/.test(path) && method === "GET") {
      const id = path.split("/").pop();
      const product = products.find((item) => item.seckillProductId === id || item.id === id);
      if (!product) throw new Error("秒杀商品不存在");
      return { ...product, productId: product.id, seckillPrice: product.price, seckillStock: product.stock, coupon: coupons.find((item) => item.id === product.couponId), endTime: "2026-09-03T18:00:00+08:00" };
    }
    if (/^\/api\/seckill\/\d+$/.test(path) && method === "POST") {
      const id = path.split("/").pop();
      const requestId = `REQ${Date.now()}`;
      mockState.seckillRequests[requestId] = { productId: id, createdAt: Date.now(), orderId: null };
      saveMockState(mockState);
      return { requestId, status: "QUEUED" };
    }
    if (path === ep.seckillPay && method === "POST") {
      const seckillProductId = String(body.seckillProductId || "");
      return {
        orderId: `20260906${Math.floor(Math.random() * 9000 + 1000)}`,
        seckillProductId,
        payUrl: "/page/user/orders",
      };
    }
    if (path.startsWith("/api/order/seckill-result/")) {
      const requestId = path.split("/").pop();
      const record = mockState.seckillRequests[requestId];
      if (!record) return { requestId, status: "NOT_FOUND" };
      if (Date.now() - record.createdAt < 1000) return { requestId, status: "PROCESSING" };
      if (!record.orderId) {
        const product = products.find((item) => item.id === record.productId);
        const usableCoupon = coupons.find((item) => mockState.claimedCoupons.includes(item.id) && item.id === product.couponId && product.price >= item.threshold);
        const discount = usableCoupon?.value || 0;
        record.orderId = `20260903${Math.floor(Math.random() * 9000 + 1000)}`;
        mockState.generatedOrders.unshift({ id: record.orderId, productId: product.id, status: "PENDING", createdAt: "2026-09-03 12:16:08", amount: product.price - discount, discount, couponName: usableCoupon?.title || "未使用优惠券", quantity: 1, payExpire: "00:15:00" });
        saveMockState(mockState);
      }
      return { requestId, status: "SUCCESS", orderId: record.orderId };
    }

    if (path === ep.couponList) {
      return coupons.map((item) => ({ ...item, received: mockState.claimedCoupons.includes(item.id) }));
    }
    if (path.startsWith("/api/coupon/") && path.endsWith("/receive") && method === "POST") {
      const id = path.split("/")[3];
      if (!mockState.claimedCoupons.includes(id)) mockState.claimedCoupons.push(id);
      saveMockState(mockState);
      return { couponId: id, status: "RECEIVED" };
    }
    if (/^\/api\/coupon\/[^/]+\/requests\/[^/]+$/.test(path) && method === "GET") {
      const id = path.split("/")[3];
      return { status: mockState.claimedCoupons.includes(id) ? "RECEIVED" : "NOT_FOUND" };
    }
    if (path === ep.myCoupons) {
      const mine = coupons.filter((item) => mockState.claimedCoupons.includes(item.id) || mockState.usedCoupons.includes(item.id));
      if (query.status === "USED") return mine.filter((item) => mockState.usedCoupons.includes(item.id)).map((item) => ({ ...item, status: "USED" }));
      if (query.status === "EXPIRED") return [];
      return mine.filter((item) => !mockState.usedCoupons.includes(item.id)).map((item) => ({ ...item, status: "UNUSED" }));
    }

    if (path === ep.orderList) {
      const orders = allOrders(mockState).filter((item) => !query.status || item.status === query.status);
      return orders.map((order) => orderWithProduct(order, mockState));
    }
    if (/^\/api\/order\/[^/]+$/.test(path) && method === "GET") {
      return orderWithProduct(allOrders(mockState).find((item) => item.id === path.split("/").pop()), mockState);
    }
    if (path.endsWith("/cancel") && method === "POST") {
      const orderId = path.split("/")[3];
      mockState.orderStatuses[orderId] = "CANCELLED";
      saveMockState(mockState);
      return { orderId, status: "CANCELLED" };
    }
    if (path === ep.paymentCreate && method === "POST") {
      mockState.orderStatuses[body.orderId] = "PAID";
      saveMockState(mockState);
      return { orderId: body.orderId, status: "PAID", payUrl: null };
    }

    if (path === ep.chat && method === "GET") {
      const matched = products[0];
      return {
        content: query.msg ? "根据你的需求，我从商城候选商品中整理了下面的推荐。" : "请描述想购买的商品。",
        products: query.msg ? [{
          product: {
            productId: matched.id,
            productName: matched.name,
            price: matched.price,
            stock: matched.stock,
            imageUrl: "/img/electronics-hero.webp",
            description: matched.description,
            brand: "闪购精选",
            keywords: "高性能,高性价比",
            sales: 1280,
            status: 1,
          },
          reason: "商品配置与描述的预算和使用场景较为匹配。",
        }] : [],
      };
    }
    if (path === ep.cartAdd && method === "POST") {
      return { productId: String(body.productId || ""), quantity: Number(body.quantity || 1) };
    }

    if (path === ep.refundEligibility) {
      const order = orderWithProduct(allOrders(mockState).find((item) => item.id === query.orderId), mockState);
      return { eligible: !!order && ["PAID", "DONE"].includes(order.status), orderId: query.orderId, amount: order?.amount || 0, reason: order ? "仍在 7 天售后期限内" : "订单不存在" };
    }
    if (path === ep.afterSaleCreate && method === "POST") {
      const order = allOrders(mockState).find((item) => item.id === body.orderId);
      const id = `AS20260903${Math.floor(Math.random() * 9000 + 1000)}`;
      mockState.afterSales[id] = { id, orderId: body.orderId, type: body.type || "RETURN_REFUND", reason: body.reason || "用户申请", amount: order?.amount || 0, status: "WAIT_RETURN", createdAt: "2026-09-03 12:18:40" };
      mockState.orderStatuses[body.orderId] = "AFTER_SALE";
      saveMockState(mockState);
      return mockState.afterSales[id];
    }
    if (path.startsWith("/api/after-sales/") && method === "GET") {
      const item = mockState.afterSales[path.split("/").pop()];
      if (!item) throw new Error("售后单不存在");
      const order = orderWithProduct(allOrders(mockState).find((order) => order.id === item.orderId), mockState);
      return { ...item, order };
    }

    throw new Error(`Mock API 尚未实现：${method} ${path}`);
  }

  window.ApiClient = { request };
  window.Api = {
    auth: {
      login: (form) => request(config.endpoints.login, {
        method: "POST",
        body: form,
        skipAuth: true,
        expectedCode: 200,
      }),
      register: (form) => request(config.endpoints.register, { method: "POST", body: form, skipAuth: true }),
      profile: () => request(config.endpoints.profile),
    },
    seckill: {
      list: (params = {}) => request(config.endpoints.seckillList, { query: params }),
      checkout: (seckillProductId) => request(config.endpoints.seckillCheckout, {
        query: { seckillProductId },
      }),
      detail: (id) => request(config.endpoints.seckillDetail(id)),
      purchase: (id, form = {}) => request(config.endpoints.seckillPurchase(id), { method: "POST", body: form }),
      pay: (form) => request(config.endpoints.seckillPay, {
        method: "POST",
        body: form,
        acceptTextResponse: true,
      }),
      result: (requestId) => request(config.endpoints.seckillResult(requestId)),
    },
    coupon: {
      list: () => request(config.endpoints.couponList),
      receive: (id, requestId) => request(config.endpoints.couponReceive(id), {
        method: "POST", headers: { "Idempotency-Key": requestId },
      }),
      claimStatus: (id, requestId) => request(config.endpoints.couponClaimStatus(id, requestId)),
      mine: (status) => request(config.endpoints.myCoupons, { query: { status } }),
    },
    order: {
      list: (status) => request(config.endpoints.orderList, { query: { status } }),
      detail: (id) => request(config.endpoints.orderDetail(id)),
      cancel: (id) => request(config.endpoints.orderCancel(id), { method: "POST" }),
      pay: (id) => request(config.endpoints.paymentCreate, {
        method: "POST", body: { orderId: id, payType: "ALIPAY" }, acceptTextResponse: true,
      }),
    },
    service: {
      chat: (message) => request(config.endpoints.chat, {
        query: { msg: message },
        timeoutMs: 60000,
      }),
      history: (conversationId) => request(config.endpoints.chatHistory(conversationId)),
    },
    cart: {
      add: (productId, quantity = 1) => request(config.endpoints.cartAdd, {
        method: "POST",
        body: { productId: String(productId), quantity },
      }),
    },
    afterSale: {
      eligibility: (orderId) => request(config.endpoints.refundEligibility, { query: { orderId } }),
      create: (form) => request(config.endpoints.afterSaleCreate, { method: "POST", body: form }),
      detail: (id) => request(config.endpoints.afterSaleDetail(id)),
    },
  };
})();
