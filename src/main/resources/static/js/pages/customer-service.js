document.addEventListener("DOMContentLoaded", () => {
  if (!UI.requireLogin(`/page/user/customer-service${location.search}`)) return;

  const messageList = document.getElementById("message-list");
  const form = document.getElementById("chat-form");
  const input = document.getElementById("chat-message");
  const submitButton = document.getElementById("chat-submit");
  let sending = false;

  function valueOr(value, fallback = "") {
    return value === null || value === undefined || value === "" ? fallback : String(value);
  }

  function numberOr(value, fallback = 0) {
    const parsed = Number(value);
    return Number.isFinite(parsed) ? parsed : fallback;
  }

  function imageUrl(value) {
    const source = valueOr(value).trim();
    return /^(https?:\/\/|\/(?!\/))/i.test(source) ? source : "/img/electronics-hero.webp";
  }

  function normalizeProduct(entry) {
    if (!entry || typeof entry !== "object") return null;

    const rawProduct = entry.product ?? entry.Product ?? entry;
    if (!rawProduct || typeof rawProduct !== "object" || Array.isArray(rawProduct) || !Object.keys(rawProduct).length) {
      return null;
    }

    const productId = valueOr(rawProduct.productId ?? rawProduct.id).trim();
    const productName = valueOr(rawProduct.productName ?? rawProduct.name).trim();
    if (!productId && !productName) return null;

    const stock = Math.max(0, numberOr(rawProduct.stock));
    const statusAvailable = rawProduct.status === undefined || rawProduct.status === null
      || String(rawProduct.status) === "1" || String(rawProduct.status).toUpperCase() === "ON_SALE";

    return {
      productId,
      typeId: valueOr(rawProduct.typeId),
      productName: productName || "未命名商品",
      price: Math.max(0, numberOr(rawProduct.price)),
      stock,
      imageUrl: imageUrl(rawProduct.imageUrl),
      description: valueOr(rawProduct.description, "暂无商品描述"),
      brand: valueOr(rawProduct.brand, "商城精选"),
      keywords: valueOr(rawProduct.keywords)
        .split(/[,，]/)
        .map((item) => item.trim())
        .filter(Boolean),
      sales: Math.max(0, numberOr(rawProduct.sales)),
      reason: valueOr(entry.reason ?? rawProduct.reason),
      available: statusAvailable && stock > 0,
    };
  }

  function normalizeResult(payload) {
    // ApiClient 通常已解包 ResponseResult.data；这里再兼容直接传入完整响应的情况。
    const data = payload && typeof payload === "object" && !Array.isArray(payload)
      && payload.data !== undefined ? payload.data : payload;

    if (!data || typeof data !== "object" || Array.isArray(data)) {
      throw new Error("AI 接口返回格式不正确");
    }

    const sourceProducts = Array.isArray(data.products)
      ? data.products
      : (data.product && typeof data.product === "object" ? [data.product] : []);

    return {
      content: typeof data.content === "string" ? data.content.trim() : "",
      products: sourceProducts.map(normalizeProduct).filter(Boolean),
    };
  }

  function keywordTags(keywords) {
    if (!keywords.length) return "";
    return `<div class="chat-product-keywords">${keywords
      .slice(0, 5)
      .map((keyword) => `<span>${UI.escapeHtml(keyword)}</span>`)
      .join("")}</div>`;
  }

  function productCard(product) {
    const id = UI.escapeHtml(product.productId);
    const name = UI.escapeHtml(product.productName);
    const reason = product.reason
      ? `<div class="chat-product-reason"><strong>推荐理由</strong><p>${UI.escapeHtml(product.reason)}</p></div>`
      : "";

    return `<article class="chat-product-card">
      <div class="chat-product-image">
        <img data-chat-product-image src="${UI.escapeHtml(product.imageUrl)}" alt="${name}" />
      </div>
      <div class="chat-product-body">
        <div class="chat-product-meta">
          <span>${UI.escapeHtml(product.brand)}</span>
          ${product.typeId ? `<span>分类 ${UI.escapeHtml(product.typeId)}</span>` : ""}
        </div>
        <h3>${name}</h3>
        <p class="chat-product-description">${UI.escapeHtml(product.description)}</p>
        ${keywordTags(product.keywords)}
        ${reason}
        <div class="chat-product-stats">
          <strong><small>¥</small>${UI.money(product.price)}</strong>
          <span>库存 ${UI.money(product.stock)} · 已售 ${UI.money(product.sales)}</span>
        </div>
        <div class="chat-product-actions">
          <button class="button button-primary button-sm" type="button" data-add-cart="${id}" ${product.available ? "" : "disabled"}>
            ${product.available ? "加入购物车" : "暂时无货"}
          </button>
          <a class="button button-light button-sm" href="/page/user/cart">进入购物车</a>
        </div>
      </div>
    </article>`;
  }

  function bindProductActions(wrapper) {
    wrapper.querySelectorAll("img[data-chat-product-image]").forEach((image) => {
      image.addEventListener("error", () => {
        image.src = "/img/electronics-hero.webp";
      }, { once: true });
    });

    wrapper.querySelectorAll("[data-add-cart]").forEach((button) => {
      button.addEventListener("click", async () => {
        const originalText = button.textContent;
        button.disabled = true;
        button.textContent = "正在加入……";
        try {
          // POST /api/cart/add，JSON 请求体为 { productId, quantity: 1 }。
          await Api.cart.add(button.dataset.addCart, 1);
          button.textContent = "已加入购物车";
          button.classList.remove("button-primary");
          button.classList.add("button-light");
          UI.toast("商品已加入购物车");
        } catch (error) {
          button.disabled = false;
          button.textContent = originalText;
          UI.toast(error.message || "加入购物车失败");
        }
      });
    });
  }

  function appendMessage(role, text, products = []) {
    const wrapper = document.createElement("div");
    wrapper.className = `message ${role}${products.length ? " has-products" : ""}`;
    const productHtml = products.length
      ? `<div class="chat-product-grid">${products.map(productCard).join("")}</div>`
      : "";
    wrapper.innerHTML = `<span class="message-avatar">${role === "assistant" ? "AI" : "我"}</span>
      <div class="message-bubble">
        ${text ? `<p>${UI.escapeHtml(text)}</p>` : ""}
        ${productHtml}
      </div>`;
    messageList.appendChild(wrapper);
    bindProductActions(wrapper);
    messageList.scrollTop = messageList.scrollHeight;
    return wrapper;
  }

  function appendLoading() {
    const wrapper = appendMessage("assistant", "正在分析你的需求，请稍候……");
    wrapper.classList.add("message-loading");
    return wrapper;
  }

  function setSending(value) {
    sending = value;
    input.disabled = value;
    submitButton.disabled = value;
    submitButton.textContent = value ? "分析中……" : "发送";
  }

  async function sendMessage(message) {
    const text = valueOr(message).trim();
    if (!text || sending) return;

    appendMessage("user", text);
    setSending(true);
    const loading = appendLoading();

    try {
      // GET /ai/chat?msg=消息；URLSearchParams 会对中文和特殊字符进行编码。
      const result = normalizeResult(await Api.service.chat(text));
      loading.remove();

      const reply = result.content || (result.products.length
        ? `根据你的需求，为你找到 ${result.products.length} 件商品：`
        : "暂时没有找到合适的商品，你可以补充预算、品类或使用场景后再试一次。");
      appendMessage("assistant", reply, result.products);
    } catch (error) {
      loading.remove();
      appendMessage("assistant", `请求失败：${error.message || "请稍后重试"}`);
    } finally {
      setSending(false);
      input.focus();
    }
  }

  form.addEventListener("submit", (event) => {
    event.preventDefault();
    const text = input.value.trim();
    if (!text || sending) return;
    input.value = "";
    sendMessage(text);
  });

  document.querySelectorAll(".quick-prompt").forEach((button) => {
    button.addEventListener("click", () => sendMessage(button.dataset.message));
  });

  appendMessage("assistant", "你好，我是 AI 智能导购。告诉我你的预算、想买的商品类型和主要用途，我会为你推荐商城中的商品。");
});
