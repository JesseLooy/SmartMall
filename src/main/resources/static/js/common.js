(() => {
  "use strict";

  const ICONS = {
    bolt: '<path d="m13 2-9 12h7l-1 8 9-12h-7l1-8Z"/>',
    arrow: '<path d="M5 12h14M13 6l6 6-6 6"/>',
    back: '<path d="m15 18-6-6 6-6"/>',
    user: '<path d="M20 21a8 8 0 0 0-16 0"/><circle cx="12" cy="7" r="4"/>',
    ticket: '<path d="M2 9a3 3 0 0 0 0 6v4h20v-4a3 3 0 0 0 0-6V5H2v4Z"/><path d="M13 5v2M13 10v2M13 15v4"/>',
    package: '<path d="m21 8-9-5-9 5 9 5 9-5Z"/><path d="m3 8 9 5 9-5v9l-9 5-9-5V8Z"/><path d="M12 13v9"/>',
    bot: '<rect x="4" y="6" width="16" height="14" rx="3"/><path d="M12 2v4M8 11h.01M16 11h.01M9 16h6"/>',
    menu: '<path d="M4 6h16M4 12h16M4 18h16"/>',
    close: '<path d="M18 6 6 18M6 6l12 12"/>',
    check: '<path d="m5 12 4 4L19 6"/>',
    shield: '<path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10Z"/><path d="m9 12 2 2 4-4"/>',
    clock: '<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/>',
    headset: '<path d="M4 14v-2a8 8 0 0 1 16 0v2"/><path d="M18 19c0 1.7-1.3 3-3 3h-3"/><rect x="3" y="13" width="4" height="6" rx="2"/><rect x="17" y="13" width="4" height="6" rx="2"/>',
    lock: '<rect x="4" y="10" width="16" height="11" rx="2"/><path d="M8 10V7a4 4 0 0 1 8 0v3"/>',
    mail: '<rect x="3" y="5" width="18" height="14" rx="2"/><path d="m3 7 9 6 9-6"/>',
    fire: '<path d="M12 22c4 0 7-3 7-7 0-5-4-8-5-12-3 2-5 5-4 9-2-1-3-2-3-4-2 2-3 4-3 7 0 4 4 7 8 7Z"/><path d="M9 18c0-2 1-3 3-5 0 2 3 3 3 5a3 3 0 0 1-6 0Z"/>',
    card: '<rect x="2" y="5" width="20" height="14" rx="2"/><path d="M2 10h20M6 15h2"/>',
    refresh: '<path d="M20 11a8 8 0 1 0 1 5"/><path d="M20 4v7h-7"/>',
    info: '<circle cx="12" cy="12" r="9"/><path d="M12 11v5M12 8h.01"/>',
    send: '<path d="m22 2-7 20-4-9-9-4 20-7Z"/><path d="M22 2 11 13"/>',
    spark: '<path d="m12 3-1.6 4.4L6 9l4.4 1.6L12 15l1.6-4.4L18 9l-4.4-1.6L12 3Z"/><path d="m5 15-.8 2.2L2 18l2.2.8L5 21l.8-2.2L8 18l-2.2-.8L5 15Z"/>',
  };

  const pageLinks = [
    ["home", "首页", "index"],
    ["seckill", "秒杀专区", "seckill"],
    ["coupons", "优惠券中心", "coupons"],
    ["my-coupons", "我的优惠券", "my-coupons"],
    ["orders", "我的订单", "orders"],
    ["service", "AI 客服", "customer-service"],
  ];

  function escapeHtml(value) {
    return String(value ?? "")
      .replaceAll("&", "&amp;")
      .replaceAll("<", "&lt;")
      .replaceAll(">", "&gt;")
      .replaceAll('"', "&quot;")
      .replaceAll("'", "&#039;");
  }

  function icon(name, label = "") {
    const aria = label ? `role="img" aria-label="${escapeHtml(label)}"` : 'aria-hidden="true"';
    return `<svg ${aria} viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">${ICONS[name] || ICONS.info}</svg>`;
  }

  function money(value) {
    return Number(value || 0).toLocaleString("zh-CN");
  }

  function query(name) {
    return new URLSearchParams(location.search).get(name);
  }

  function getUser() {
    try {
      return JSON.parse(localStorage.getItem(AppConfig.USER_KEY) || "null");
    } catch (_) {
      return null;
    }
  }

  function setAuth(token, user) {
    localStorage.setItem(AppConfig.TOKEN_KEY, token);
    localStorage.setItem(AppConfig.USER_KEY, JSON.stringify(user));
  }

  function clearAuth() {
    localStorage.removeItem(AppConfig.TOKEN_KEY);
    localStorage.removeItem(AppConfig.USER_KEY);
  }

  function requireLogin(returnUrl = location.pathname.split("/").pop() + location.search) {
    if (getUser()) return true;
    location.href = `login?redirect=${encodeURIComponent(returnUrl)}`;
    return false;
  }

  function toast(message) {
    let region = document.getElementById("toast-region");
    if (!region) {
      region = document.createElement("div");
      region.id = "toast-region";
      region.className = "toast-region";
      region.setAttribute("aria-live", "polite");
      document.body.appendChild(region);
    }
    const item = document.createElement("div");
    item.className = "toast";
    item.innerHTML = `${icon("check")}<span>${escapeHtml(message)}</span>`;
    region.appendChild(item);
    setTimeout(() => item.remove(), 2800);
  }

  function statusPill(status) {
    const map = {
      PENDING: ["待支付", "status-pending"],
      PAID: ["已支付", "status-paid"],
      DONE: ["已完成", "status-done"],
      CANCELED: ["已取消", "status-cancelled"],
      CANCELLED: ["已取消", "status-cancelled"],
      AFTER_SALE: ["售后处理中", "status-after-sale"],
    };
    const [label, className] = map[status] || [status, "status-cancelled"];
    return `<span class="status ${className}">${label}</span>`;
  }

  function productCard(product) {
    return `<article class="product-card">
      <a href="seckill-detail?id=${product.id}" aria-label="查看 ${escapeHtml(product.name)} 详情">
        <div class="product-image-wrap ${product.imageClass}"><img src="assets/electronics-hero.webp" alt="${escapeHtml(product.name)}" /><span class="card-badge">${escapeHtml(product.badge)}</span></div>
      </a>
      <div class="product-body">
        <span class="product-meta">${escapeHtml(product.category)} · 14:00 场</span>
        <h3 class="product-name"><a href="seckill-detail?id=${product.id}">${escapeHtml(product.name)}</a></h3>
        <div class="price-row"><span class="price"><small>¥</small>${money(product.price)}</span><span class="original-price">¥${money(product.originalPrice)}</span></div>
        <div class="stock-row"><div class="stock-track"><span style="width:${product.soldPercent}%"></span></div><span>仅剩 ${product.stock} 件</span></div>
        <div class="card-actions"><a class="button button-primary button-sm" href="seckill-detail?id=${product.id}">立即抢购 ${icon("arrow")}</a><a class="button button-light button-sm" href="customer-service?productId=${product.id}" aria-label="咨询商品">${icon("headset")}</a></div>
      </div>
    </article>`;
  }

  function loading(container, text = "正在加载数据……") {
    container.innerHTML = `<div class="empty-state"><span class="empty-icon">${icon("refresh")}</span><h2>${escapeHtml(text)}</h2><p>正在请求对应接口，请稍候。</p></div>`;
  }

  function error(container, err, retryHandler) {
    container.innerHTML = `<div class="empty-state"><span class="empty-icon">${icon("info")}</span><h2>数据加载失败</h2><p>${escapeHtml(err.message || "请检查 Gateway 地址和后端服务状态。")}</p><button class="button button-primary" id="retry-button" type="button">重新请求</button></div>`;
    document.getElementById("retry-button")?.addEventListener("click", retryHandler);
  }

  function mountLayout() {
    const current = document.body.dataset.page || "";
    const user = getUser();
    const header = document.getElementById("site-header");
    const footer = document.getElementById("site-footer");
    if (header) {
      header.className = "site-header";
      header.innerHTML = `<div class="header-shell"><a class="brand" href="index"><span class="brand-mark">${icon("bolt")}</span><span>闪购实验室</span></a><nav class="main-nav" id="main-nav" aria-label="主导航">${pageLinks.map(([key, label, href]) => `<a class="nav-link ${current === key ? "active" : ""}" href="${href}">${label}</a>`).join("")}</nav><div class="header-actions">${user ? `<button class="user-pill" id="account-button" type="button"><span class="user-avatar">${escapeHtml(user.username.slice(0, 1))}</span><span>${escapeHtml(user.username)}</span></button>` : `<a class="header-login" href="login">${icon("user")}<span>登录</span></a>`}<button class="menu-button" id="menu-button" type="button" aria-controls="main-nav" aria-expanded="false">${icon("menu")}</button></div></div>`;
      document.getElementById("menu-button")?.addEventListener("click", (event) => {
        const nav = document.getElementById("main-nav");
        const open = nav.classList.toggle("open");
        event.currentTarget.setAttribute("aria-expanded", String(open));
      });
      document.getElementById("account-button")?.addEventListener("click", () => {
        if (confirm("是否退出当前登录账户？")) {
          clearAuth();
          location.href = "index";
        }
      });
    }
    if (footer) {
      footer.className = "site-footer";
      footer.innerHTML = `<div class="shell footer-shell"><span>© 2026 闪购实验室 · 多页面前端原型</span><div class="footer-links"><a href="coupons">领券中心</a><a href="orders">订单帮助</a><a href="customer-service">AI 售后</a></div></div>`;
    }
  }

  window.UI = { escapeHtml, icon, money, query, getUser, setAuth, clearAuth, requireLogin, toast, statusPill, productCard, loading, error };
  document.addEventListener("DOMContentLoaded", mountLayout);
})();
