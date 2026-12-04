document.addEventListener("DOMContentLoaded", () => {
  const loginForm = document.getElementById("login-form");
  const registerForm = document.getElementById("register-form");

  loginForm?.addEventListener("submit", async (event) => {
    event.preventDefault();
    const button = loginForm.querySelector('button[type="submit"]');
    button.disabled = true;
    button.textContent = "登录中……";
    try {
      const formData = new FormData(loginForm);
      const username = String(formData.get("username") || "").trim();
      const password = String(formData.get("password") || "");

      // POST /api/user/login；公共请求层会取出 ResponseResult.data。
      // 当前接口的 data 就是 JWT 字符串。
      const jwt = await Api.auth.login({ username, password });
      if (typeof jwt !== "string" || !jwt.trim()) {
        throw new Error("登录成功，但服务器没有返回有效的 JWT");
      }

      UI.setAuth(jwt.trim(), { username });
      location.href = "/page/user/index";
    } catch (error) {
      UI.toast(error.message);
      button.disabled = false;
      button.textContent = "登录";
    }
  });

  registerForm?.addEventListener("submit", async (event) => {
    event.preventDefault();
    const button = registerForm.querySelector('button[type="submit"]');
    button.disabled = true;
    button.textContent = "注册中……";
    try {
      const form = Object.fromEntries(new FormData(registerForm));
      // POST /api/user/register；返回 token 后与登录流程一致。
      const result = await Api.auth.register(form);
      UI.setAuth(result.token, result.user);
      location.href = "index";
    } catch (error) {
      UI.toast(error.message);
      button.disabled = false;
      button.textContent = "注册并登录";
    }
  });
});
