/**
 * 所有后端地址集中配置在这里。
 * 自动使用当前页面的协议、域名和端口，不写死部署地址。
 * 例如页面来自 http://localhost:9000，登录请求就是
 * http://localhost:9000/api/user/login。
 */
window.AppConfig = Object.freeze({
  MOCK_MODE: false,
  BASE_URL: window.location.origin,
  TIMEOUT_MS: 10000,
  TOKEN_KEY: "flash_token",
  USER_KEY: "flash_user",
  endpoints: {
    login: "/api/user/login",
    register: "/api/user/register",
    profile: "/api/user/me",
    seckillList: "/api/seckill/list",
    seckillCheckout: "/api/seckill/sec-checkout",
    seckillDetail: (id) => `/api/seckill/${id}`,
    seckillPurchase: (id) => `/api/seckill/${id}`,
    seckillPay: "/api/seckill/pay",
    seckillResult: (requestId) => `/api/order/seckill-result/${requestId}`,
    couponList: "/api/coupon/list",
    couponReceive: (id) => `/api/coupon/${id}/receive`,
    couponClaimStatus: (id, requestId) => `/api/coupon/${id}/requests/${encodeURIComponent(requestId)}`,
    myCoupons: "/api/coupon/mine",
    orderList: "/api/order/list",
    orderDetail: (id) => `/api/order/${id}`,
    orderCancel: (id) => `/api/order/${id}/cancel`,
    paymentCreate: "/api/payment/create",
    chat: "/ai/chat",
    chatHistory: (conversationId) => `/api/customer-service/conversations/${conversationId}/messages`,
    cartAdd: "/api/cart/add",
    refundEligibility: "/api/after-sales/eligibility",
    afterSaleCreate: "/api/after-sales",
    afterSaleDetail: (id) => `/api/after-sales/${id}`,
  },
});
