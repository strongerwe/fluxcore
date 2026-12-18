const eye = document.querySelector(".eye");
const password = document.querySelector("#password");
function reveal(visible) {
  password.type = visible ? "text" : "password";
  eye.setAttribute("aria-pressed", String(visible));
  eye.setAttribute("aria-label", visible ? "隐藏密码" : "显示密码");
}
if (eye) {
  eye.hidden = false;
  eye.addEventListener("click", () => reveal(password.type === "password"));
}
const form = document.querySelector("form");
if (form) {
  const submit = form.querySelector('[type="submit"]');
  const original = [...submit.childNodes];
  form.addEventListener("submit", (event) => {
    if (submit.disabled) {
      event.preventDefault();
      return;
    }
    if (eye) reveal(false);
    submit.disabled = true;
    submit.textContent = form.action.endsWith("/register") ? "正在注册…" : eye ? "正在登录…" : "正在退出…";
  });
  window.addEventListener("pageshow", (event) => {
    if (!event.persisted) return;
    submit.disabled = false;
    submit.replaceChildren(...original);
    if (eye) {
      password.value = "";
      reveal(false);
    }
  });
}
