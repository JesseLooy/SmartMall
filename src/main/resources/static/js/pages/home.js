document.addEventListener("DOMContentLoaded", () => {
  const list = document.getElementById("home-product-list");
  const activityName = document.getElementById("home-activity-name");
  const activitySummary = document.getElementById("home-activity-summary");
  const sectionTitle = document.getElementById("home-section-title");
  const sectionSummary = document.getElementById("home-section-summary");
  const countdownLabel = document.getElementById("home-countdown-label");
  const countdown = document.getElementById("home-countdown");
  let countdownTimer = null;

  function text(value, fallback = "—") {
    return value === null || value === undefined || value === ""
      ? fallback
      : String(value);
  }

  function number(value) {
    const parsed = Number(value);
    return Number.isFinite(parsed) ? parsed : 0;
  }

  function imageSource(value) {
    const source = text(value, "").trim();
    return /^(https?:\/\/|\/(?!\/))/i.test(source)
      ? source
      : "/img/electronics-hero.webp";
  }

  function formatDateTime(value) {
    return text(value).replace("T", " ");
  }

  function formatTimeRange(startTime, endTime) {
    const start = formatDateTime(startTime);
    const end = formatDateTime(endTime);
    if (start === "—" || end === "—") return "活动时间待定";
    return `${start.slice(5, 16)} 至 ${end.slice(5, 16)}`;
  }

  function extractProducts(payload) {
    const data = payload && typeof payload === "object" && !Array.isArray(payload)
      && payload.data !== undefined
      ? payload.data
      : payload;

    if (Array.isArray(data)) return data;
    if (Array.isArray(data?.records)) return data.records;
    if (Array.isArray(data?.list)) return data.list;
    throw new Error("秒杀接口返回格式不正确：没有找到商品数组");
  }

  function normalizeProduct(product) {
    if (!product || typeof product !== "object") {
      throw new Error("秒杀商品数据格式不正确");
    }

    const sales = Math.max(0, number(product.sales));
    const stock = Math.max(0, number(product.seckillStock ?? product.stock));
    const total = sales + stock;

    return {
      activityId: text(product.activityId, ""),
      activityName: text(product.activityName, "限时秒杀"),
      brand: text(product.brand, "精选品牌"),
      description: text(product.description, "暂无商品描述"),
      endTime: text(product.endTime, ""),
      imageUrl: imageSource(product.imageUrl),
      limitPerUser: Math.max(0, number(product.limitPerUser)),
      originalPrice: number(product.originalPrice),
      productId: text(product.productId, ""),
      productName: text(product.productName ?? product.name, "未命名商品"),
      sales,
      seckillPrice: number(product.seckillPrice ?? product.price),
      // 19 位 ID 必须保持字符串，不能转换为 Number。
      seckillProductId: text(product.seckillProductId ?? product.id, ""),
      seckillStock: stock,
      soldPercent: total > 0 ? Math.min(100, Math.round((sales / total) * 100)) : 0,
      startTime: text(product.startTime, ""),
    };
  }

  function productCard(product) {
    const id = encodeURIComponent(product.seckillProductId);
    const productName = UI.escapeHtml(product.productName);
    const description = UI.escapeHtml(product.description);
    const timeRange = UI.escapeHtml(formatTimeRange(product.startTime, product.endTime));

    return `<article class="product-card">
      <a href="seckill-detail?id=${id}" aria-label="查看 ${productName} 详情">
        <div class="product-image-wrap">
          <img data-home-product-image src="${UI.escapeHtml(product.imageUrl)}" alt="${productName}" />
          <span class="card-badge">${UI.escapeHtml(product.activityName)}</span>
        </div>
      </a>
      <div class="product-body">
        <span class="product-meta">${UI.escapeHtml(product.brand)} · ${timeRange}</span>
        <h3 class="product-name"><a href="seckill-detail?id=${id}">${productName}</a></h3>
        <p class="home-product-description">${description}</p>
        <div class="price-row">
          <span class="price"><small>¥</small>${UI.money(product.seckillPrice)}</span>
          <span class="original-price">¥${UI.money(product.originalPrice)}</span>
        </div>
        <div class="stock-row">
          <div class="stock-track"><span style="width:${product.soldPercent}%"></span></div>
          <span>已售 ${UI.escapeHtml(product.sales)} · 仅剩 ${UI.escapeHtml(product.seckillStock)} 件</span>
        </div>
        <div class="home-product-extra">
          <span>商品 ID：${UI.escapeHtml(product.productId)}</span>
          <span>每人限购 ${UI.escapeHtml(product.limitPerUser)} 件</span>
        </div>
        <div class="card-actions">
          <a class="button button-primary button-sm" href="seckill-detail?id=${id}">立即抢购 ${UI.icon("arrow")}</a>
          <a class="button button-light button-sm" href="customer-service?productId=${encodeURIComponent(product.productId)}" aria-label="咨询商品">${UI.icon("headset")}</a>
        </div>
      </div>
    </article>`;
  }

  function bindImageFallbacks() {
    list.querySelectorAll("img[data-home-product-image]").forEach((image) => {
      image.addEventListener("error", () => {
        image.src = "/img/electronics-hero.webp";
      }, { once: true });
    });
  }

  function updateActivityText(products) {
    const names = [...new Set(products.map((product) => product.activityName))];
    const first = products[0];
    const heading = names.length === 1 ? names[0] : `${names.length} 个秒杀活动正在进行`;

    activityName.textContent = heading;
    sectionTitle.textContent = heading;
    activitySummary.textContent = `当前共有 ${products.length} 件秒杀商品，活动库存实时更新。`;
    sectionSummary.textContent = `${formatTimeRange(first.startTime, first.endTime)}，点击商品可进入付款详情。`;
  }

  function startCountdown(products) {
    if (countdownTimer) clearInterval(countdownTimer);

    const now = Date.now();
    const starts = products
      .map((product) => Date.parse(product.startTime))
      .filter(Number.isFinite)
      .sort((a, b) => a - b);
    const ends = products
      .map((product) => Date.parse(product.endTime))
      .filter(Number.isFinite)
      .sort((a, b) => a - b);

    const nextStart = starts.find((time) => time > now);
    const nextEnd = ends.find((time) => time > now);
    const target = nextStart && (!nextEnd || nextStart < nextEnd) ? nextStart : nextEnd;

    if (!target) {
      countdownLabel.textContent = "本场状态";
      countdown.textContent = "已结束";
      return;
    }

    countdownLabel.textContent = target === nextStart ? "本场距开始" : "本场距结束";
    const renderCountdown = () => {
      const seconds = Math.max(0, Math.floor((target - Date.now()) / 1000));
      const hours = String(Math.floor(seconds / 3600)).padStart(2, "0");
      const minutes = String(Math.floor((seconds % 3600) / 60)).padStart(2, "0");
      const remainingSeconds = String(seconds % 60).padStart(2, "0");
      countdown.textContent = `${hours}:${minutes}:${remainingSeconds}`;
      if (seconds === 0) {
        clearInterval(countdownTimer);
        countdownTimer = null;
      }
    };

    renderCountdown();
    countdownTimer = setInterval(renderCountdown, 1000);
  }

  async function loadProducts() {
    UI.loading(list, "正在加载今日秒杀");
    try {
      // ApiClient 已自动解包 { code, message, data }，这里最终得到 data 数组。
      const products = extractProducts(await Api.seckill.list()).map(normalizeProduct);
      if (!products.length) {
        if (countdownTimer) {
          clearInterval(countdownTimer);
          countdownTimer = null;
        }
        list.innerHTML = '<div class="empty-state"><h2>当前没有正在进行的秒杀</h2><p>请稍后再来查看新的活动。</p></div>';
        activityName.textContent = "暂无进行中的秒杀";
        activitySummary.textContent = "新的秒杀活动准备中。";
        sectionTitle.textContent = "暂无秒杀商品";
        sectionSummary.textContent = "请稍后刷新页面。";
        countdownLabel.textContent = "本场状态";
        countdown.textContent = "未开始";
        return;
      }

      list.innerHTML = products.map(productCard).join("");
      bindImageFallbacks();
      updateActivityText(products);
      startCountdown(products);
    } catch (error) {
      if (countdownTimer) {
        clearInterval(countdownTimer);
        countdownTimer = null;
      }
      UI.error(list, error, loadProducts);
      activityName.textContent = "秒杀数据加载失败";
      activitySummary.textContent = "请检查接口返回内容后重试。";
      countdownLabel.textContent = "本场状态";
      countdown.textContent = "--:--:--";
    }
  }

  loadProducts();
});
