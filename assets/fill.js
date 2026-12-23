(function(expectedOrigin, username, password) {
  "use strict";
  if (location.protocol !== "https:" || location.origin !== expectedOrigin || window.top !== window) return false;
  const visible = el => !el.disabled && !el.readOnly && el.getClientRects().length > 0 &&
    getComputedStyle(el).visibility === "visible" && getComputedStyle(el).display !== "none";
  const passes = Array.from(document.querySelectorAll('input[type="password"]')).filter(visible);
  if (passes.length !== 1) return false;
  const p = passes[0], form = p.form;
  if (!form) return false;
  try {
    if (new URL(form.action || location.href, location.href).origin !== expectedOrigin) return false;
    if (form.method.toLowerCase() !== "post") return false;
  } catch (_) { return false; }
  const users = Array.from(form.elements).filter(el => el instanceof HTMLInputElement && visible(el) &&
    ["text","email","tel"].includes(el.type) && !["off","one-time-code"].includes(el.autocomplete));
  const preferred = users.find(el => el.autocomplete === "username") || users.find(el => el.type === "email");
  const u = preferred || (users.length === 1 ? users[0] : null);
  if (username && !u) return false;
  const set = (el, value) => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, "value").set.call(el, value);
    el.dispatchEvent(new Event("input", { bubbles: true }));
    el.dispatchEvent(new Event("change", { bubbles: true }));
  };
  if (u) set(u, username);
  if (location.origin !== expectedOrigin || !p.isConnected || p.form !== form ||
      new URL(form.action || location.href, location.href).origin !== expectedOrigin || form.method.toLowerCase() !== "post") return false;
  set(p, password);
  return true; // never auto-submit
})
